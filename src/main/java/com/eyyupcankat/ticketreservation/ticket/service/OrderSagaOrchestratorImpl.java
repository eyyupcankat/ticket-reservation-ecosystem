package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.lock.DistributedLockService;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeResult;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundRequest;
import com.eyyupcankat.ticketreservation.payment.service.PaymentService;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.seat.service.SeatLockService;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.service.TicketPurchaseTransactionDelegate.PendingPurchaseContext;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.UUID;

/**
 * {@link OrderSagaOrchestrator} arayüzünün 3 fazlı Saga Orkestrasyon implementasyonu.
 *
 * <p><b>Kritik Mimari Kural — Zero Lock/TX Starvation:</b>
 * Bu sınıf bilerek {@code @Transactional} ile işaretlenmemiştir. Harici ödeme ağ geçidi
 * çağrıları ({@link PaymentService#charge} ve telafi {@link PaymentService#refund})
 * sırasında ne PostgreSQL veritabanı bağlantısı (HikariCP) ne de Redisson dağıtık kilidi
 * ({@code lock:seat:{seatId}}) tutulur. Böylece yüksek eşzamanlılık altında ödeme gecikmeleri
 * bağlantı havuzunu veya kilit katmanını tüketemez.
 *
 * <p><b>3 Fazlı Yürütme Akışı:</b>
 * <ol>
 *   <li><b>Faz 1 (Kısa Mutex + Kısa {@code REQUIRES_NEW} TX):</b> Yetki, organizatör KYC,
 *       koltuk kilidi ve dinamik fiyat doğrulanır; {@code PENDING} bilet açılır. 9:59 ek süresi
 *       tetiklendiyse Redis hold anahtarı aynı kısa mutex içinde uzatılır.</li>
 *   <li><b>Faz 2 (Kilit YOK, Transaction YOK):</b> Harici ödeme ağ geçidinden tahsilat alınır.
 *       Tahsilat başarısız olursa kısa mutex altında {@code PENDING} bilet iptal edilir ve
 *       orijinal hata fail-secure olarak yeniden fırlatılır.</li>
 *   <li><b>Faz 3a (Kısa Mutex + Kısa {@code REQUIRES_NEW} TX):</b> Koltuk kilidi yeniden
 *       doğrulanır, bilet {@code COMPLETED}, koltuk {@code SOLD} yapılır, Outbox olayı yazılır
 *       ve Redis hold anahtarı temizlenir.</li>
 *   <li><b>Faz 3b (Kilit ve Transaction DIŞINDA Telafi):</b> Faz 3a veritabanı kesinleştirmesi
 *       herhangi bir nedenle başarısız olursa (kilit kaybı, iyimser kilit çakışması veya DB hatası)
 *       mutex serbest bırakıldıktan sonra otomatik iade ({@code paymentService.refund}) çağrılır.
 *       İade başarısız olursa {@code PAYMENT_COMPENSATION_FAILED} outbox olayı kaydedilir ve
 *       Faz 3a hatası her koşulda yukarı fırlatılır. (Not: DB commit'i tamamlandıktan sonraki
 *       Redis {@code evictHoldKey} hatası kesinleşmiş bileti asla iade ettirmez; DB tek doğruluk
 *       kaynağıdır ve hold anahtarı TTL sonunda otomatik silinir.)</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderSagaOrchestratorImpl implements OrderSagaOrchestrator {

    private static final String LOCK_PREFIX = "lock:seat:";
    private static final long MUTEX_WAIT_TIME_MS = 3000L;
    private static final long MUTEX_LEASE_TIME_MS = 5000L;
    private static final String DEFAULT_CURRENCY = "TRY";
    private static final String COMPENSATION_CONVERSATION_PREFIX = "comp-";
    private static final String COMPENSATION_REASON = "Saga Phase 3a finalization failed";

    private final SeatRepository seatRepository;
    private final SecurityService securityService;
    private final DistributedLockService distributedLockService;
    private final TicketPurchaseTransactionDelegate purchaseTransactionDelegate;
    private final PaymentService paymentService;
    private final SeatLockService seatLockService;

    /**
     * Bilet satın alma işlemini 3 fazlı Saga orkestrasyonu ile yürütür.
     *
     * @param requestDto satın alma isteği
     * @return başarıyla kesinleştirilen biletin detaylı DTO'su
     * @throws BaseException parametre eksikse, koltuk bulunamazsa, Faz 1 doğrulaması, Faz 2 ödeme
     *                       tahsilatı veya Faz 3a kesinleştirmesi başarısız olursa
     */
    @Override
    public TicketResponseDto purchaseTicket(TicketPurchaseRequestDto requestDto) {
        if (requestDto == null
                || requestDto.getSeatId() == null
                || requestDto.getUserId() == null
                || requestDto.getEventId() == null) {
            throw new BaseException(MessageType.INVALID_LOCK_PARAMETER,
                    "Purchase request, userId, seatId and eventId cannot be null");
        }

        // Fail-Fast: Veritabanında olmayan rastgele seatId'ler için Redis'te gereksiz kilit açılmasını önle
        if (!seatRepository.existsById(requestDto.getSeatId())) {
            throw new BaseException(MessageType.SEAT_NOT_FOUND, "id", requestDto.getSeatId().toString());
        }

        User currentUser = securityService.getAuthenticatedUser();
        UUID authenticatedUserId = currentUser.getId();
        boolean isAdmin = Role.ADMIN.equals(currentUser.getRole());

        String resolvedCurrency = resolveCurrency(requestDto.getCurrency());
        String mutexKey = LOCK_PREFIX + requestDto.getSeatId();

        // FAZ 1: Kısa mutex + kısa REQUIRES_NEW transaction ile PENDING bilet oluştur ve gerekirse hold TTL uzat
        PendingPurchaseContext ctx = distributedLockService.executeWithLock(
                mutexKey,
                MUTEX_WAIT_TIME_MS,
                MUTEX_LEASE_TIME_MS,
                () -> {
                    PendingPurchaseContext prepared = purchaseTransactionDelegate.preparePendingTicket(
                            requestDto,
                            authenticatedUserId,
                            isAdmin
                    );
                    // 9:59 ek süresi uygulandıysa DB commit'i hemen ardından Redis hold TTL'i de senkronize uzatılır
                    if (prepared.holdExtended()) {
                        seatLockService.extendHoldKey(
                                prepared.seatId(),
                                prepared.userId(),
                                prepared.extendedTtlSeconds()
                        );
                    }
                    return prepared;
                }
        );

        // FAZ 2: KİLİT YOK, DB TRANSACTION YOK — Harici ödeme ağ geçidi tahsilatı (Zero Lock/TX Starvation)
        PaymentChargeRequest chargeRequest = new PaymentChargeRequest(
                ctx.ticketId().toString(),
                ctx.ticketId(),
                ctx.userId(),
                ctx.purchasePrice(),
                resolvedCurrency,
                requestDto.getCardToken(),
                ctx.subMerchantKey(),
                ctx.organizerNetAmount()
        );

        PaymentChargeResult chargeResult;
        try {
            chargeResult = paymentService.charge(chargeRequest);
        } catch (RuntimeException chargeEx) {
            log.warn("Saga Phase 2 payment charge failed for ticket=[{}], seat=[{}]. Cancelling PENDING ticket.",
                    ctx.ticketId(), ctx.seatId(), chargeEx);
            cancelPendingTicketUnderShortLock(mutexKey, ctx.ticketId(), chargeEx);
            throw chargeEx;
        }

        // FAZ 3a: Kısa mutex + kısa REQUIRES_NEW transaction ile bileti COMPLETED, koltuğu SOLD yap ve hold key sil
        try {
            return distributedLockService.executeWithLock(
                    mutexKey,
                    MUTEX_WAIT_TIME_MS,
                    MUTEX_LEASE_TIME_MS,
                    () -> {
                        TicketResponseDto response = purchaseTransactionDelegate.finalizeCompletedTicket(
                                ctx,
                                chargeResult
                        );
                        // DB commit'i (REQUIRES_NEW) burada tamamlanmıştır: bilet COMPLETED, koltuk SOLD ve Outbox
                        // kaydı kalıcıdır. Post-commit Redis evictHoldKey hatası kesinleşmiş bileti asla Faz 3b
                        // telafi iadesine düşürmemelidir (PostgreSQL = Source of Truth; hold key TTL ile düşer).
                        try {
                            seatLockService.evictHoldKey(ctx.seatId());
                        } catch (RuntimeException evictEx) {
                            log.warn("Post-commit Redis hold key eviction failed for committed ticket=[{}], seat=[{}]. "
                                            + "Skipping compensation refund because DB commit succeeded; hold key will expire via TTL.",
                                    ctx.ticketId(), ctx.seatId(), evictEx);
                        }
                        return response;
                    }
            );
        } catch (RuntimeException phase3aEx) {
            // FAZ 3b: Mutex burada tamamen serbesttir. Harici telafi iadesi (refund) kilit ve TX DIŞINDA yürütülür.
            log.error("Saga Phase 3a finalization failed after payment [transId={}]. "
                            + "Initiating Phase 3b compensation refund for ticket=[{}].",
                    chargeResult.paymentTransId(), ctx.ticketId(), phase3aEx);
            executeCompensationRefund(ctx, chargeResult, resolvedCurrency);
            throw phase3aEx;
        }
    }

    /**
     * Faz 2 ödeme hatası sonrasında kısa dağıtık kilit alarak {@code PENDING} bileti iptal eder.
     * İptal sırasında ek bir hata oluşursa orijinal ödeme hatasını ezmemek için {@code addSuppressed}
     * ile ekler ve loglar (bilet temizliği için arka plan sweeper'ı ikinci güvenlik ağı olarak kalır).
     *
     * @param mutexKey       koltuk dağıtık kilit anahtarı
     * @param ticketId       iptal edilecek {@code PENDING} bilet kimliği
     * @param originalCharge orijinal Faz 2 ödeme istisnası
     */
    private void cancelPendingTicketUnderShortLock(String mutexKey, UUID ticketId, RuntimeException originalCharge) {
        try {
            distributedLockService.executeWithLock(
                    mutexKey,
                    MUTEX_WAIT_TIME_MS,
                    MUTEX_LEASE_TIME_MS,
                    () -> purchaseTransactionDelegate.cancelPendingTicket(ticketId)
            );
        } catch (RuntimeException cancelEx) {
            log.error("Failed to cancel PENDING ticket [{}] after Phase 2 payment failure", ticketId, cancelEx);
            originalCharge.addSuppressed(cancelEx);
        }
    }

    /**
     * <b>Saga Faz 3b (Telafi İadesi):</b> Dağıtık kilit ve veritabanı transaction'ı tamamen serbestken
     * ödeme sağlayıcısına otomatik iade (refund) isteği gönderir.
     *
     * <p>İade başarılıysa {@code PENDING} bilet kısa bir {@code REQUIRES_NEW} transaction ile
     * {@code CANCELLED} yapılır. İade de başarısız olursa kritik hata loglanır ve
     * {@link TicketPurchaseTransactionDelegate#recordCompensationFailureOutbox} ile
     * {@code PAYMENT_COMPENSATION_FAILED} outbox kaydı oluşturulur.
     *
     * @param ctx              Faz 1 satın alma bağlamı
     * @param chargeResult     Faz 2'de başarılı olan tahsilat sonucu
     * @param resolvedCurrency normalize edilmiş para birimi kodu (örn. {@code "TRY"})
     */
    private void executeCompensationRefund(
            PendingPurchaseContext ctx,
            PaymentChargeResult chargeResult,
            String resolvedCurrency) {

        PaymentRefundRequest refundRequest = new PaymentRefundRequest(
                COMPENSATION_CONVERSATION_PREFIX + ctx.ticketId(),
                chargeResult.paymentTransId(),
                chargeResult.paymentItemTransId(),
                ctx.purchasePrice(),
                resolvedCurrency,
                COMPENSATION_REASON
        );

        try {
            paymentService.refund(refundRequest);
            log.info("Saga Phase 3b compensation refund succeeded for ticket=[{}], transId=[{}]",
                    ctx.ticketId(), chargeResult.paymentTransId());
            try {
                purchaseTransactionDelegate.cancelPendingTicket(ctx.ticketId());
            } catch (RuntimeException cancelEx) {
                log.error("Failed to cancel PENDING ticket [{}] after successful compensation refund",
                        ctx.ticketId(), cancelEx);
            }
        } catch (RuntimeException refundEx) {
            String failureReason = (refundEx.getMessage() != null && !refundEx.getMessage().isBlank())
                    ? refundEx.getMessage()
                    : refundEx.getClass().getSimpleName();
            log.error("CRITICAL: Saga Phase 3b compensation refund FAILED for ticket=[{}], transId=[{}]. "
                            + "Persisting PAYMENT_COMPENSATION_FAILED outbox event.",
                    ctx.ticketId(), chargeResult.paymentTransId(), refundEx);
            try {
                purchaseTransactionDelegate.recordCompensationFailureOutbox(
                        ctx,
                        chargeResult.paymentTransId(),
                        failureReason
                );
            } catch (RuntimeException outboxEx) {
                log.error("CRITICAL: Failed to persist PAYMENT_COMPENSATION_FAILED outbox event for ticket=[{}], transId=[{}]",
                        ctx.ticketId(), chargeResult.paymentTransId(), outboxEx);
            }
        }
    }

    /**
     * İstekten gelen para birimi kodunu normalize eder; null veya boş ise varsayılan {@code "TRY"} döner.
     *
     * @param currency ham para birimi kodu
     * @return büyük harfli geçerli para birimi kodu
     */
    private String resolveCurrency(String currency) {
        if (currency == null || currency.isBlank()) {
            return DEFAULT_CURRENCY;
        }
        return currency.trim().toUpperCase(Locale.ROOT);
    }
}
