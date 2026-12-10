package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.PaymentCompensationFailedEventPayload;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.TicketPurchasedEventPayload;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeResult;
import com.eyyupcankat.ticketreservation.payment.enums.PayoutStatus;
import com.eyyupcankat.ticketreservation.pricing.service.PricingService;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.ticket.mapper.TicketMapper;
import com.eyyupcankat.ticketreservation.ticket.repository.OutboxEventRepository;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.UUID;

/**
 * 3 Fazlı Bilet Satın Alma Saga akışının kısa ve atomik veritabanı adımlarını
 * ({@code Propagation.REQUIRES_NEW}) yürüten delegatör bileşenidir.
 *
 * <p><b>Mimarideki Rolü ve Tasarım Kararları:</b>
 * <ul>
 *   <li><b>Transaction-Lock Scope İzolasyonu:</b> Her fazın veritabanı işlemi ayrı ve kısa bir
 *       {@code REQUIRES_NEW} transaction'ında yürütülür. Böylece Redisson dağıtık kilidi
 *       ({@code lock:seat:{seatId}}) ile veritabanı bağlantısı asla harici ödeme ağ geçidi
 *       çağrısı boyunca tutulmaz (Zero Lock/TX Starvation).</li>
 *   <li><b>Faz 1 (Prepare):</b> IDOR, organizatör KYC, katı rezervasyon el sıkışması
 *       (Strict Hold-Before-Purchase), 9:59 ödeme ek süresi (Payment Grace Window),
 *       dinamik fiyatlandırma ve kuruş kayıpsız komisyon hesaplamasını yaparak
 *       {@link TicketStatus#PENDING} bilet kaydını oluşturur.</li>
 *   <li><b>Faz 3a (Finalize):</b> Ödeme sonrası koltuk kilidini yeniden doğrular,
 *       256-bit kriptografik QR hash üretir, koltuğu {@code SOLD} durumuna geçirir ve
 *       {@link OutboxEventType#TICKET_PURCHASED} olayını aynı transaction'da yazar.</li>
 *   <li><b>Faz 3b (Compensate Helpers):</b> Başarısız ödeme veya kesinleştirme sonrası
 *       {@code PENDING} bileti iptal eder; telafi iadesi de başarısız olursa kritik
 *       {@link OutboxEventType#PAYMENT_COMPENSATION_FAILED} outbox kaydını kalıcılaştırır.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TicketPurchaseTransactionDelegate {

    private static final long PAYMENT_GRACE_WINDOW_SECONDS = 120L;
    private static final BigDecimal PLATFORM_COMMISSION_RATE = new BigDecimal("0.10");
    private static final int QR_TOKEN_BYTE_LENGTH = 32;
    private static final int CRITICAL_OUTBOX_PRIORITY = 10;
    private static final String AGGREGATE_TYPE_TICKET = "TICKET";
    private static final String AGGREGATE_TYPE_PAYMENT = "PAYMENT";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final TicketRepository ticketRepository;
    private final SeatRepository seatRepository;
    private final EventRepository eventRepository;
    private final UserRepository userRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final PricingService pricingService;
    private final TicketMapper ticketMapper;
    private final ObjectMapper objectMapper;

    /**
     * Saga Faz 1 sonucunda üretilen ve Faz 2 (ödeme) ile Faz 3a/3b (kesinleştirme/telafi)
     * adımlarına aktarılan değişmez (immutable) satın alma bağlam kaydı.
     *
     * @param ticketId           Faz 1'de oluşturulan {@code PENDING} bilet kimliği
     * @param seatId             satın alınan koltuk kimliği
     * @param eventId            ilgili etkinlik kimliği
     * @param userId             alıcı kullanıcı kimliği
     * @param buyerEmail         alıcı e-posta adresi (Outbox bildirim yükü için)
     * @param seatCode           koltuk kodu (örn. {@code "A-12"})
     * @param eventName          etkinlik adı
     * @param eventDate          etkinlik tarihi
     * @param venueName          mekan adı
     * @param purchasePrice      dinamik fiyatlandırma ile kesinleştirilen toplam tutar (scale 2)
     * @param platformCommission %10 platform komisyonu (scale 2)
     * @param organizerNetAmount organizatöre aktarılacak net hakediş tutarı ({@code purchasePrice - platformCommission})
     * @param subMerchantKey     organizatörün ödeme sağlayıcısındaki alt üye işyeri anahtarı
     * @param holdExtended       9:59 ek süresi uygulanıp koltuk TTL'inin uzatılıp uzatılmadığı
     * @param extendedTtlSeconds {@code holdExtended = true} ise Redis hold anahtarına uygulanacak TTL (saniye)
     */
    public record PendingPurchaseContext(
            UUID ticketId,
            UUID seatId,
            UUID eventId,
            UUID userId,
            String buyerEmail,
            String seatCode,
            String eventName,
            LocalDateTime eventDate,
            String venueName,
            BigDecimal purchasePrice,
            BigDecimal platformCommission,
            BigDecimal organizerNetAmount,
            String subMerchantKey,
            boolean holdExtended,
            long extendedTtlSeconds
    ) {
    }

    /**
     * <b>Saga Faz 1 (Prepare):</b> Kısa dağıtık kilit koruması altında tüm güvenlik, KYC ve
     * koltuk kilit kontrollerini yürütür; dinamik fiyatı ve komisyon kırılımını hesaplayarak
     * {@link TicketStatus#PENDING} statüsünde bir bilet kaydı oluşturur.
     *
     * <p><b>Özel Tasarım Ayrıntıları:</b>
     * <ul>
     *   <li><b>9:59 Ödeme Ek Süresi (Payment Grace Window):</b> Koltuğun kalan kilit süresi
     *       2 dakikanın ({@code 120s}) altındaysa DB'deki {@code lockExpiresAt} alanı 120 saniye
     *       ileri alınır ve {@code holdExtended = true} bayrağı dönülür. Orkestratör bu bayrağı
     *       görünce kısa mutex içindeyken Redis hold TTL'ini de senkronize uzatır.</li>
     *   <li><b>Kuruş Kayıpsız Komisyon Hesabı:</b> {@code organizerNetAmount = purchasePrice - platformCommission}
     *       formülüyle toplamın daima {@code purchasePrice} değerine eşit olması garanti edilir.</li>
     *   <li><b>Partial Unique Index Koruması:</b> {@code saveAndFlush} sırasında aynı koltuk için
     *       aktif bilet çakışması oluşursa {@link DataIntegrityViolationException} yakalanır ve
     *       fail-secure olarak {@link MessageType#TICKET_PURCHASE_IN_PROGRESS} (409 Conflict) fırlatılır.</li>
     * </ul>
     *
     * @param requestDto          satın alma isteği
     * @param authenticatedUserId JWT oturumundan doğrulanan aktif kullanıcı UUID'si
     * @param isAdmin             aktif kullanıcının ADMIN rolüne sahip olup olmadığı
     * @return sonraki Saga fazlarına aktarılacak {@link PendingPurchaseContext} bağlamı
     * @throws BaseException IDOR ihlali, eksik varlık, organizatör KYC eksikliği, kilit uyumsuzluğu
     *                       veya eşzamanlı satın alma çakışması durumlarında
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public PendingPurchaseContext preparePendingTicket(
            TicketPurchaseRequestDto requestDto,
            UUID authenticatedUserId,
            boolean isAdmin) {

        // 1. Güvenlik ve IDOR Denetimi: JWT kullanıcısı kendi adına işlem yapabilir (ADMIN hariç)
        if (!isAdmin && (authenticatedUserId == null || !authenticatedUserId.equals(requestDto.getUserId()))) {
            log.warn("Fail-Secure IDOR attempt: Authenticated user [{}] tried to purchase ticket for user [{}]",
                    authenticatedUserId, requestDto.getUserId());
            throw new BaseException(MessageType.ACCESS_DENIED);
        }

        // 2. Temel Varlık Kontrolleri
        User buyer = userRepository.findById(requestDto.getUserId())
                .orElseThrow(() -> new BaseException(MessageType.USER_NOT_FOUND, "id", requestDto.getUserId().toString()));

        Seat seat = seatRepository.findById(requestDto.getSeatId())
                .orElseThrow(() -> new BaseException(MessageType.SEAT_NOT_FOUND, "id", requestDto.getSeatId().toString()));

        Event event = eventRepository.findById(requestDto.getEventId())
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", requestDto.getEventId().toString()));

        // 2.1 Koltuk-Etkinlik Tutarlılığı (Cross-Event Tampering Koruması)
        if (!event.getId().equals(seat.getEventId())) {
            log.warn("Fail-Secure: Seat [id={}] belongs to event [{}], not requested event [{}]",
                    seat.getId(), seat.getEventId(), event.getId());
            throw new BaseException(MessageType.SEAT_NOT_FOUND, "id", seat.getId().toString());
        }

        // 3. Etkinlik Durum Kontrolü: Yalnızca PUBLISHED etkinliklere bilet kesilebilir
        if (!EventStatus.PUBLISHED.equals(event.getStatus())) {
            log.warn("Fail-Secure: Event [{}] is in status [{}] and not available for ticket purchase",
                    event.getId(), event.getStatus());
            throw new BaseException(
                    MessageType.EVENT_NOT_AVAILABLE_FOR_PURCHASE,
                    event.getId().toString(),
                    event.getStatus().name()
            );
        }

        // 3.1 Organizatör KYC (Sub-Merchant) Kontrolü: Alt üye işyeri anahtarı olmadan satış yapılamaz
        User organizer = userRepository.findById(event.getUserId())
                .orElseThrow(() -> new BaseException(MessageType.USER_NOT_FOUND, "id", event.getUserId().toString()));
        if (organizer.getSubMerchantKey() == null || organizer.getSubMerchantKey().isBlank()) {
            log.warn("Fail-Secure: Organizer [{}] for event [{}] has not completed sub-merchant KYC onboarding",
                    organizer.getId(), event.getId());
            throw new BaseException(MessageType.ORGANIZER_KYC_REQUIRED);
        }

        // 4. Katı Rezervasyon Modeli (Strict Hold-Before-Purchase) & Kilit El Sıkışması
        if (SeatStatus.SOLD.equals(seat.getStatus()) || SeatStatus.BLOCKED.equals(seat.getStatus())) {
            log.warn("Fail-Secure: Seat [id={}] cannot be purchased because status is [{}]",
                    seat.getId(), seat.getStatus());
            throw new BaseException(MessageType.SEAT_ALREADY_RESERVED, seat.getSeatCode());
        }

        if (!SeatStatus.LOCKED.equals(seat.getStatus())) {
            log.warn("Fail-Secure: Direct purchase rejected for seat [id={}] in status [{}]. Must be LOCKED first.",
                    seat.getId(), seat.getStatus());
            throw new BaseException(
                    MessageType.SEAT_NOT_LOCKED_FOR_PURCHASE,
                    seat.getSeatCode(),
                    seat.getStatus().name()
            );
        }

        // 5. Tembel Süre Aşımı Denetimi (Lazy Expiration Check)
        if (seat.isLockExpired()) {
            log.warn("Fail-Secure: Seat [id={}] lock expired at [{}]. Purchase rejected.",
                    seat.getId(), seat.getLockExpiresAt());
            throw new BaseException(MessageType.SEAT_LOCK_EXPIRED, seat.getSeatCode());
        }

        // 6. Kilit Sahipliği Doğrulaması (Handshake)
        if (seat.getLockedBy() == null || !seat.getLockedBy().equals(requestDto.getUserId())) {
            log.warn("Fail-Secure: User [{}] attempted to purchase seat [id={}] locked by [{}]",
                    requestDto.getUserId(), seat.getId(), seat.getLockedBy());
            throw new BaseException(MessageType.SEAT_ALREADY_LOCKED_BY_OTHER, seat.getSeatCode());
        }

        // 7. 9:59 Ödeme Ek Süresi (Payment Grace Window): Ödeme ağ geçidi yanıt beklerken kilidin düşmesini önle
        boolean holdExtended = false;
        long extendedTtlSeconds = 0L;
        Instant now = Instant.now();
        if (seat.getLockExpiresAt() != null) {
            long remainingSeconds = Duration.between(now, seat.getLockExpiresAt()).getSeconds();
            if (remainingSeconds < PAYMENT_GRACE_WINDOW_SECONDS) {
                seat.setLockExpiresAt(now.plusSeconds(PAYMENT_GRACE_WINDOW_SECONDS));
                seatRepository.save(seat);
                holdExtended = true;
                extendedTtlSeconds = PAYMENT_GRACE_WINDOW_SECONDS;
                log.info("Payment grace window applied: Seat [id={}] hold extended to {}s for user [{}]",
                        seat.getId(), PAYMENT_GRACE_WINDOW_SECONDS, requestDto.getUserId());
            }
        }

        // 8. Dinamik Fiyatlandırma ve Kuruş Kayıpsız Komisyon Hesaplaması (Price Tampering Koruması)
        BigDecimal purchasePrice = pricingService.calculateDynamicSeatPrice(seat.getId())
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal platformCommission = purchasePrice
                .multiply(PLATFORM_COMMISSION_RATE)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal organizerNetAmount = purchasePrice
                .subtract(platformCommission)
                .setScale(2, RoundingMode.HALF_UP);

        // 9. PENDING Bilet Kaydı (Partial Unique Index ihlalini anında yakalamak için saveAndFlush kullanılır)
        Ticket pendingTicket = Ticket.builder()
                .userId(requestDto.getUserId())
                .seatId(seat.getId())
                .eventId(event.getId())
                .purchasePrice(purchasePrice)
                .platformCommission(platformCommission)
                .organizerNetAmount(organizerNetAmount)
                .qrCodeHash(null)
                .status(TicketStatus.PENDING)
                .payoutStatus(PayoutStatus.HELD)
                .build();

        Ticket savedTicket;
        try {
            savedTicket = ticketRepository.saveAndFlush(pendingTicket);
        } catch (DataIntegrityViolationException ex) {
            log.warn("Fail-Secure: Active ticket already exists for seat [{}] (partial unique index conflict)",
                    seat.getSeatCode(), ex);
            throw new BaseException(MessageType.TICKET_PURCHASE_IN_PROGRESS, seat.getSeatCode());
        }

        log.info("Saga Phase 1 prepared: pendingTicket=[{}] user=[{}] seat=[{}] price=[{}] commission=[{}] net=[{}]",
                savedTicket.getId(), requestDto.getUserId(), seat.getSeatCode(),
                purchasePrice, platformCommission, organizerNetAmount);

        return new PendingPurchaseContext(
                savedTicket.getId(),
                seat.getId(),
                event.getId(),
                requestDto.getUserId(),
                buyer.getEmail(),
                seat.getSeatCode(),
                event.getName(),
                event.getDate(),
                event.getVenueName(),
                purchasePrice,
                platformCommission,
                organizerNetAmount,
                organizer.getSubMerchantKey(),
                holdExtended,
                extendedTtlSeconds
        );
    }

    /**
     * <b>Saga Faz 3a (Finalize):</b> Harici ödeme başarılı olduktan sonra kısa dağıtık kilit altında
     * koltuk kilit durumunu yeniden doğrular, 256-bit kriptografik QR hash üretir, bileti
     * {@link TicketStatus#COMPLETED} ve koltuğu {@link SeatStatus#SOLD} durumuna geçirir ve
     * {@link OutboxEventType#TICKET_PURCHASED} olayını atomik olarak kaydeder.
     *
     * <p><b>Kilit Kaybı (Lock Lost) Koruması:</b> Ödeme sürerken koltuk kilidi süresi dolmuş,
     * başka bir kullanıcıya geçmiş veya statüsü değişmişse koltuk üzerinde hiçbir mutasyon yapılmadan
     * {@link MessageType#SEAT_LOCK_EXPIRED} fırlatılır. Orkestratör bu hatayı yakaladığında kilit
     * serbest bırakıldıktan sonra Faz 3b telafi iadesini (compensation refund) başlatır.
     *
     * @param ctx          Faz 1'den aktarılan satın alma bağlamı
     * @param chargeResult Faz 2'de ödeme ağ geçidinden dönen başarılı tahsilat sonucu
     * @return kesinleştirilen biletin detaylı yanıt DTO'su
     * @throws BaseException bilet/koltuk bulunamazsa, bilet {@code PENDING} değilse, koltuk kilidi
     *                       kaybedildiyse veya Outbox JSON serileştirmesi başarısız olursa
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public TicketResponseDto finalizeCompletedTicket(
            PendingPurchaseContext ctx,
            PaymentChargeResult chargeResult) {

        Seat seat = seatRepository.findById(ctx.seatId())
                .orElseThrow(() -> new BaseException(MessageType.SEAT_NOT_FOUND, "id", ctx.seatId().toString()));

        Ticket ticket = ticketRepository.findById(ctx.ticketId())
                .orElseThrow(() -> new BaseException(MessageType.TICKET_NOT_FOUND, "id", ctx.ticketId().toString()));

        if (!TicketStatus.PENDING.equals(ticket.getStatus())) {
            log.warn("Fail-Secure: Ticket [{}] is in unexpected status [{}] during Phase 3a finalization",
                    ticket.getId(), ticket.getStatus());
            throw new BaseException(
                    MessageType.PAYMENT_FAILED,
                    ticket.getId().toString(),
                    "Ticket is no longer in PENDING state. Current status: " + ticket.getStatus()
            );
        }

        // Faz 2 (ödeme I/O) sırasında koltuk kilidinin hâlâ bu kullanıcıda ve geçerli olduğunu doğrula;
        // geçersizse koltuğa dokunmadan fırlat ki Faz 3b kilit dışında otomatik iade başlatsın.
        if (!SeatStatus.LOCKED.equals(seat.getStatus())
                || seat.isLockExpired()
                || !ctx.userId().equals(seat.getLockedBy())) {
            log.error("Saga Phase 3a lock lost: seat=[{}], status=[{}], lockedBy=[{}], expired=[{}], expectedUser=[{}]",
                    seat.getId(), seat.getStatus(), seat.getLockedBy(), seat.isLockExpired(), ctx.userId());
            throw new BaseException(MessageType.SEAT_LOCK_EXPIRED, ctx.seatCode());
        }

        // 256-bit kriptografik olarak güvenli QR doğrulama hash'i üret (tahmin edilemez kapı geçiş bileti)
        String qrCodeHash = generateSecureQrCodeHash();

        ticket.setStatus(TicketStatus.COMPLETED);
        ticket.setPaymentTransId(chargeResult.paymentTransId());
        ticket.setPaymentItemTransId(chargeResult.paymentItemTransId());
        ticket.setPayoutStatus(PayoutStatus.HELD);
        ticket.setQrCodeHash(qrCodeHash);
        Ticket completedTicket = ticketRepository.save(ticket);

        // State Pattern ile koltuk durum geçişi (LOCKED -> SOLD) ve @Version iyimser kilitleme koruması
        seat.sell();
        seatRepository.save(seat);

        // Transactional Outbox: Bilet satışı ve bildirim olayı aynı PostgreSQL transaction'ında atomik yazılır
        TicketPurchasedEventPayload eventPayload = new TicketPurchasedEventPayload(
                completedTicket.getId(),
                ctx.eventId(),
                ctx.seatId(),
                ctx.seatCode(),
                ctx.eventName(),
                ctx.buyerEmail(),
                ctx.purchasePrice()
        );
        OutboxEvent outboxEvent = OutboxEvent.builder()
                .aggregateType(AGGREGATE_TYPE_TICKET)
                .aggregateId(completedTicket.getId())
                .eventType(OutboxEventType.TICKET_PURCHASED)
                .payloadJson(serializePayload(eventPayload))
                .build();
        outboxEventRepository.save(outboxEvent);

        log.info("Saga Phase 3a finalized: ticket=[{}] user=[{}] seat=[{}] transId=[{}]",
                completedTicket.getId(), ctx.userId(), ctx.seatCode(), chargeResult.paymentTransId());

        return ticketMapper.toDetailedResponseDto(
                completedTicket,
                ctx.eventName(),
                ctx.eventDate(),
                ctx.venueName(),
                ctx.seatCode()
        );
    }

    /**
     * <b>Saga Telafi Yardımcısı (Cancel Pending):</b> Ödeme başarısız olduğunda veya Faz 3b telafi
     * iadesi tamamlandığında hâlâ {@link TicketStatus#PENDING} durumundaki bileti
     * {@link TicketStatus#CANCELLED} statüsüne çeker.
     *
     * <p>İdempotent davranır: Bilet bulunamazsa veya zaten {@code PENDING} dışındaki bir
     * durumdaysa mevcut duruma dokunmadan döner.
     *
     * @param ticketId iptal edilecek {@code PENDING} biletin UUID'si
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void cancelPendingTicket(UUID ticketId) {
        ticketRepository.findById(ticketId).ifPresent(ticket -> {
            if (TicketStatus.PENDING.equals(ticket.getStatus())) {
                ticket.setStatus(TicketStatus.CANCELLED);
                ticketRepository.save(ticket);
                log.info("Pending ticket [{}] transitioned to CANCELLED", ticketId);
            }
        });
    }

    /**
     * <b>Saga Faz 3b Kritik Telafi Hatası Kaydı:</b> Ödeme alındıktan sonra Faz 3a kesinleştirme
     * başarısız olup otomatik telafi iadesi (compensation refund) de başarısız olduğunda,
     * {@code PENDING} bileti iptal eder ve operasyonel/asenkron müdahale için
     * {@link OutboxEventType#PAYMENT_COMPENSATION_FAILED} outbox olayını yüksek öncelikle kaydeder.
     *
     * @param ctx            Faz 1 satın alma bağlamı
     * @param paymentTransId iadesi başarısız olan ödeme sağlayıcısı işlem kimliği
     * @param reason         telafi iadesinin başarısız olma gerekçesi
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordCompensationFailureOutbox(
            PendingPurchaseContext ctx,
            String paymentTransId,
            String reason) {

        ticketRepository.findById(ctx.ticketId()).ifPresent(ticket -> {
            if (TicketStatus.PENDING.equals(ticket.getStatus())) {
                ticket.setStatus(TicketStatus.CANCELLED);
                ticketRepository.save(ticket);
            }
        });

        PaymentCompensationFailedEventPayload payload = new PaymentCompensationFailedEventPayload(
                ctx.ticketId(),
                ctx.seatId(),
                ctx.userId(),
                paymentTransId,
                reason
        );

        OutboxEvent compensationOutbox = OutboxEvent.builder()
                .aggregateType(AGGREGATE_TYPE_PAYMENT)
                .aggregateId(ctx.ticketId())
                .eventType(OutboxEventType.PAYMENT_COMPENSATION_FAILED)
                .payloadJson(serializePayload(payload))
                .priority(CRITICAL_OUTBOX_PRIORITY)
                .build();
        outboxEventRepository.save(compensationOutbox);

        log.error("Recorded PAYMENT_COMPENSATION_FAILED outbox event for ticket=[{}], transId=[{}]",
                ctx.ticketId(), paymentTransId);
    }

    /**
     * {@link SecureRandom} kullanarak 256-bit (32 byte) kriptografik olarak güvenli,
     * URL-safe Base64 (padding'siz) QR doğrulama kodu üretir.
     *
     * @return benzersiz ve tahmin edilemez QR doğrulama hash dizesi
     */
    private String generateSecureQrCodeHash() {
        byte[] randomBytes = new byte[QR_TOKEN_BYTE_LENGTH];
        SECURE_RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    /**
     * Outbox olay yükünü (DTO) JSON metnine serileştirir; hata durumunda sessizce yutmak yerine
     * fail-secure olarak {@link BaseException} fırlatarak aktif transaction'ı geri alır.
     *
     * @param payload JSON'a dönüştürülecek olay yükü nesnesi
     * @return serileştirilmiş JSON metni
     * @throws BaseException serileştirme hatası oluşursa
     */
    private String serializePayload(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            log.error("Fail-Secure: Failed to serialize outbox payload of type [{}]",
                    payload.getClass().getSimpleName(), ex);
            throw new BaseException(MessageType.GENERAL_EXCEPTION);
        }
    }
}
