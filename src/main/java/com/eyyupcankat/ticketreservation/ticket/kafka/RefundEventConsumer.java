package com.eyyupcankat.ticketreservation.ticket.kafka;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.notification.kafka.KafkaConsumerIdempotencyService;
import com.eyyupcankat.ticketreservation.notification.kafka.KafkaEventProducerService;
import com.eyyupcankat.ticketreservation.notification.kafka.NonRetryableKafkaMessageException;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.TicketRefundRequestedEventPayload;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.TicketRefundedEventPayload;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundRequest;
import com.eyyupcankat.ticketreservation.payment.enums.PayoutStatus;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentGatewayException;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentRejectedException;
import com.eyyupcankat.ticketreservation.payment.service.PaymentService;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.seat.service.SeatLockService;
import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxStatus;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.ticket.repository.OutboxEventRepository;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * {@code ticket-refund-requested} Kafka topic'ini dinleyerek asenkron bilet iade koreografisini
 * yürüten tüketici (consumer) servisi.
 *
 * <p><b>Mimarideki Rolü ve Kritik Tasarım Kararları:</b>
 * <ul>
 *   <li><b>Zero TX Starvation (Bağlantı Havuzu Koruması):</b> Dinleyici metot kasıtlı olarak
 *       {@code @Transactional} ile işaretlenmemiştir. Harici ödeme ağ geçidi çağrısı
 *       ({@link PaymentService#refund}) herhangi bir veritabanı transaction'ı veya dağıtık kilit
 *       tutulmadan yürütülür; durum geçişleri yalnızca kısa {@link TransactionTemplate} blokları
 *       içinde atomik olarak gerçekleştirilir.</li>
 *   <li><b>İki Katmanlı Idempotency (Redis + DB):</b> Önce {@link KafkaConsumerIdempotencyService}
 *       ile dağıtık {@code PROCESSING}/{@code DONE} koruması sağlanır, ardından veritabanındaki
 *       biletin hâlâ {@link TicketStatus#REFUND_PENDING} durumunda olduğu doğrulanır.</li>
 *   <li><b>Deterministik Ağ Geçidi İadesi &amp; "Already Refunded" Koruması:</b> Ödeme sağlayıcısına
 *       {@code "refund-" + ticketId} biçiminde deterministik {@code conversationId} gönderilir.
 *       Yeniden denemelerde sağlayıcı işlemin daha önce iade edildiğini bildirirse bu durum hata
 *       değil idempotent başarı kabul edilir.</li>
 *   <li><b>Hata Ayrımı (5xx Retry vs 4xx Terminal):</b> Geçici ağ geçidi kesintileri (5xx /
 *       {@link PaymentGatewayException} / {@link MessageType#REFUND_GATEWAY_UNAVAILABLE}) yeniden
 *       fırlatılarak Kafka retry + {@code .DLT} akışına devredilir. Kalıcı iş kuralı redlerinde
 *       (4xx / {@link PaymentRejectedException}) bilet kısa TX içinde {@link TicketStatus#REFUND_FAILED}
 *       yapılır, koltuk {@code SOLD} durumunda bırakılır ve olay {@code DONE} işaretlenir.</li>
 *   <li><b>Post-Commit Redis Temizliği:</b> İade DB commit'i tamamlandıktan sonra varsa bayat
 *       {@code hold:seat:{seatId}} anahtarı temizlenir; bu temizlikteki olası bir Redis kesintisi
 *       kesinleşmiş iadeyi asla geri döndürmez.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefundEventConsumer {

    /**
     * İade tüketicisinin Kafka consumer group ve Redis idempotency namespace kimliği.
     */
    public static final String CONSUMER_GROUP = "refund-consumer-group";

    private static final String TOPIC_TICKET_REFUND_REQUESTED = "ticket-refund-requested";
    private static final String AGGREGATE_TYPE_TICKET = "TICKET";
    private static final String DEFAULT_CURRENCY = "TRY";
    private static final String DEFAULT_REASON = "USER_REQUESTED";
    private static final String REFUND_CONVERSATION_PREFIX = "refund-";
    private static final String UNKNOWN_EVENT_NAME = "Unknown Event";
    private static final String UNKNOWN_USER_EMAIL = "unknown@ticketreservation.local";

    private final KafkaConsumerIdempotencyService idempotencyService;
    private final TransactionTemplate transactionTemplate;
    private final PaymentService paymentService;
    private final TicketRepository ticketRepository;
    private final SeatRepository seatRepository;
    private final EventRepository eventRepository;
    private final UserRepository userRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final SeatLockService seatLockService;
    private final ObjectMapper objectMapper;

    /**
     * {@code ticket-refund-requested} topic'inden gelen iade talebi olaylarını tüketir ve
     * asenkron ödeme iadesi + koltuk serbest bırakma + bildirim outbox akışını orkestre eder.
     *
     * <p><b>Yürütme Akışı:</b>
     * <ol>
     *   <li>{@code X-Outbox-Event-Id} başlığını doğrular ve Redis üzerinde atomik {@code PROCESSING}
     *       kilidi edinir (eksik başlık veya bozuk payload -> {@link NonRetryableKafkaMessageException}).</li>
     *   <li>Bileti veritabanından okur; bilet {@code REFUND_PENDING} değilse DB-seviyesi idempotency
     *       gereği ödeme çağrısı yapmadan olayı {@code DONE} olarak kapatır.</li>
     *   <li>Veritabanı transaction'ı ve kilit <b>dışında</b> {@link PaymentService#refund} çağrısını yapar.</li>
     *   <li>5xx / ağ geçidi erişilemezlik hatasında kilidi bırakıp istisnayı yeniden fırlatır (Kafka retry/DLT).</li>
     *   <li>4xx iş kuralı reddinde "already refunded" değilse kısa TX ile bileti {@code REFUND_FAILED}
     *       yapar, koltuğu {@code SOLD} bırakır ve olayı {@code DONE} olarak kapatır.</li>
     *   <li>Başarılı iadede kısa TX ile bileti {@code REFUNDED}, hakedişi {@code REFUNDED}, koltuğu
     *       {@code AVAILABLE} ({@link Seat#releaseForRefund()}) yapar ve {@code TicketRefundedEvent}
     *       Outbox kaydını yazar; commit sonrasında bayat Redis hold anahtarını temizler.</li>
     * </ol>
     *
     * @param payload       JSON formatındaki {@link TicketRefundRequestedEventPayload} gövdesi
     * @param outboxEventId deduplication için zorunlu {@code X-Outbox-Event-Id} başlık değeri
     */
    // Kasıtlı olarak @Transactional YOK: Harici PaymentService.refund I/O çağrısı sırasında DB bağlantısı tutulmaz.
    @KafkaListener(
            topics = TOPIC_TICKET_REFUND_REQUESTED,
            groupId = CONSUMER_GROUP,
            containerFactory = "kafkaListenerContainerFactory"
    )
    public void onTicketRefundRequested(
            @Payload(required = false) String payload,
            @Header(name = KafkaEventProducerService.HEADER_OUTBOX_EVENT_ID, required = false) String outboxEventId) {

        if (isBlank(outboxEventId)) {
            throw new NonRetryableKafkaMessageException(
                    "Missing X-Outbox-Event-Id header for topic: " + TOPIC_TICKET_REFUND_REQUESTED);
        }

        if (!idempotencyService.tryAcquireProcessing(CONSUMER_GROUP, outboxEventId)) {
            log.info("Skipping duplicate or in-progress refund Kafka message: topic={}, outboxEventId={}",
                    TOPIC_TICKET_REFUND_REQUESTED, outboxEventId);
            return;
        }

        try {
            processRefundEvent(payload);
            idempotencyService.markProcessed(CONSUMER_GROUP, outboxEventId);
        } catch (JsonProcessingException ex) {
            safeReleaseOnFailure(outboxEventId, ex);
            throw new NonRetryableKafkaMessageException(
                    "Invalid JSON payload for topic: " + TOPIC_TICKET_REFUND_REQUESTED, ex);
        } catch (RuntimeException | Error ex) {
            safeReleaseOnFailure(outboxEventId, ex);
            throw ex;
        }
    }

    /**
     * Mesaj gövdesini deserialize edip doğruladıktan sonra iade koreografisinin ana adımlarını yürütür.
     *
     * @param rawPayload Kafka'dan gelen ham JSON gövdesi
     * @throws JsonProcessingException geçersiz JSON formatında
     */
    private void processRefundEvent(String rawPayload) throws JsonProcessingException {
        if (isBlank(rawPayload)) {
            throw new NonRetryableKafkaMessageException("Empty payload for topic: " + TOPIC_TICKET_REFUND_REQUESTED);
        }

        TicketRefundRequestedEventPayload event = objectMapper.readValue(
                rawPayload, TicketRefundRequestedEventPayload.class);

        if (event.ticketId() == null
                || isBlank(event.paymentTransId())
                || event.refundAmount() == null
                || event.refundAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new NonRetryableKafkaMessageException(
                    "Missing or invalid required fields (ticketId/paymentTransId/refundAmount) "
                            + "in TicketRefundRequestedEventPayload");
        }

        // 1. Veritabanı seviyesi durum doğrulaması (TX dışı okuma)
        Ticket ticket = ticketRepository.findById(event.ticketId())
                .orElseThrow(() -> new NonRetryableKafkaMessageException(
                        "Ticket not found for refund processing: " + event.ticketId()));

        if (!TicketStatus.REFUND_PENDING.equals(ticket.getStatus())) {
            log.info("Skipping refund for ticket [{}]: DB-level idempotency check saw status [{}] (expected REFUND_PENDING)",
                    ticket.getId(), ticket.getStatus());
            return;
        }

        // 2. Harici ödeme ağ geçidi çağrısı — KİLİT VE DB TRANSACTION DIŞINDA (Zero TX Starvation)
        String resolvedCurrency = isBlank(event.currency())
                ? DEFAULT_CURRENCY
                : event.currency().trim().toUpperCase(Locale.ROOT);
        String resolvedReason = isBlank(event.reason())
                ? DEFAULT_REASON
                : event.reason().trim();

        PaymentRefundRequest refundRequest = new PaymentRefundRequest(
                REFUND_CONVERSATION_PREFIX + ticket.getId(),
                event.paymentTransId(),
                event.paymentItemTransId(),
                event.refundAmount(),
                resolvedCurrency,
                resolvedReason
        );

        try {
            paymentService.refund(refundRequest);
        } catch (PaymentGatewayException ex) {
            log.warn("Transient payment gateway failure during refund for ticket [{}]; releasing lock for Kafka retry/DLT",
                    ticket.getId(), ex);
            throw ex;
        } catch (PaymentRejectedException ex) {
            if (isAlreadyRefundedMessage(ex.getMessage())) {
                // Ağ geçidi işlemin daha önce iade edildiğini bildirdiyse retry idempotency gereği başarı sayılır.
                log.info("Gateway reported payment already refunded for ticket [{}]; treating as idempotent success",
                        ticket.getId());
            } else {
                log.warn("Permanent 4xx payment rejection during refund for ticket [{}]: {}",
                        ticket.getId(), ex.getMessage());
                markRefundFailedInShortTx(ticket.getId());
                return;
            }
        } catch (BaseException ex) {
            MessageType type = ex.getMessageType();
            if (MessageType.REFUND_GATEWAY_UNAVAILABLE.equals(type)
                    || MessageType.PAYMENT_GATEWAY_UNAVAILABLE.equals(type)) {
                log.warn("Payment gateway unavailable [{}] during refund for ticket [{}]; releasing lock for Kafka retry/DLT",
                        type, ticket.getId(), ex);
                throw ex;
            }
            if (MessageType.PAYMENT_REJECTED.equals(type)
                    || MessageType.INVALID_PAYMENT_REQUEST.equals(type)) {
                if (isAlreadyRefundedMessage(ex.getMessage())) {
                    log.info("Gateway BaseException reported payment already refunded for ticket [{}]; treating as idempotent success",
                            ticket.getId());
                } else {
                    log.warn("Permanent 4xx BaseException [{}] during refund for ticket [{}]: {}",
                            type, ticket.getId(), ex.getMessage());
                    markRefundFailedInShortTx(ticket.getId());
                    return;
                }
            } else {
                throw ex;
            }
        }

        // 3. Başarılı (veya idempotent "already refunded") iade kesinleştirmesi — Kısa atomik DB TX
        UUID releasedSeatId = finalizeRefundSuccessInShortTx(ticket.getId());

        // 4. DB commit'i tamamlandıktan sonra varsa bayat Redis hold anahtarını temizle
        if (releasedSeatId != null) {
            try {
                seatLockService.evictHoldKey(releasedSeatId);
            } catch (RuntimeException evictEx) {
                // DB commit'i tamamlandığı için bilet REFUNDED ve koltuk AVAILABLE durumundadır.
                // Post-commit Redis evictHoldKey hatası yeniden fırlatılırsa mesaj Kafka tarafından tekrar
                // işlenip gereksiz iade denemesine yol açabilir; bayat hold anahtarı TTL sonunda otomatik silinir.
                log.warn("Post-commit Redis hold key eviction failed for refunded ticket [{}], seat [{}]. "
                                + "DB commit succeeded; stale hold key will expire via TTL.",
                        ticket.getId(), releasedSeatId, evictEx);
            }
        }
    }

    /**
     * Kalıcı 4xx iş kuralı reddi durumunda kısa bir transaction içinde bileti yeniden okuyup
     * {@link TicketStatus#REFUND_FAILED} statüsüne geçirir.
     *
     * <p><b>Güvenlik Kuralı:</b> İade gerçekleşmediği için koltuk {@code SOLD} durumunda kalır
     * (asla serbest bırakılmaz) ve {@code TicketRefundedEvent} üretilmez.
     *
     * @param ticketId durumu güncellenecek bilet kimliği
     */
    private void markRefundFailedInShortTx(UUID ticketId) {
        transactionTemplate.executeWithoutResult(status -> {
            Ticket freshTicket = ticketRepository.findById(ticketId).orElse(null);
            if (freshTicket == null || !TicketStatus.REFUND_PENDING.equals(freshTicket.getStatus())) {
                log.info("Skipping REFUND_FAILED update for ticket [{}]: status is no longer REFUND_PENDING", ticketId);
                return;
            }
            freshTicket.setStatus(TicketStatus.REFUND_FAILED);
            ticketRepository.save(freshTicket);
            log.info("Ticket [{}] transitioned to REFUND_FAILED after permanent gateway rejection; seat remains SOLD",
                    ticketId);
        });
    }

    /**
     * Ödeme sağlayıcısı iadesi onaylandıktan sonra kısa ve atomik bir transaction içinde
     * bileti {@link TicketStatus#REFUNDED}, hakedişi {@link PayoutStatus#REFUNDED}, koltuğu
     * {@code AVAILABLE} ({@link Seat#releaseForRefund()}) durumuna geçirir ve aynı transaction'da
     * {@link OutboxEventType#TICKET_REFUNDED} bildirim olayını kaydeder.
     *
     * @param ticketId kesinleştirilecek bilet kimliği
     * @return koltuk serbest bırakıldıysa ilgili koltuk UUID'si; bilet artık {@code REFUND_PENDING}
     *         değilse {@code null}
     */
    private UUID finalizeRefundSuccessInShortTx(UUID ticketId) {
        AtomicReference<UUID> releasedSeatIdRef = new AtomicReference<>();

        transactionTemplate.executeWithoutResult(status -> {
            Ticket freshTicket = ticketRepository.findById(ticketId).orElse(null);
            if (freshTicket == null || !TicketStatus.REFUND_PENDING.equals(freshTicket.getStatus())) {
                log.info("Skipping REFUNDED finalization for ticket [{}]: status is no longer REFUND_PENDING", ticketId);
                return;
            }

            freshTicket.setStatus(TicketStatus.REFUNDED);
            freshTicket.setPayoutStatus(PayoutStatus.REFUNDED);
            ticketRepository.save(freshTicket);

            Seat seat = seatRepository.findById(freshTicket.getSeatId()).orElse(null);
            if (seat != null) {
                seat.releaseForRefund();
                seatRepository.save(seat);
                releasedSeatIdRef.set(seat.getId());
            } else {
                log.warn("Seat [{}] not found during refund finalization for ticket [{}]",
                        freshTicket.getSeatId(), freshTicket.getId());
            }

            String eventName = eventRepository.findById(freshTicket.getEventId())
                    .map(Event::getName)
                    .filter(name -> !name.isBlank())
                    .orElse(UNKNOWN_EVENT_NAME);
            String userEmail = userRepository.findById(freshTicket.getUserId())
                    .map(User::getEmail)
                    .filter(email -> !email.isBlank())
                    .orElse(UNKNOWN_USER_EMAIL);

            TicketRefundedEventPayload refundedPayload = new TicketRefundedEventPayload(
                    freshTicket.getId(),
                    freshTicket.getEventId(),
                    eventName,
                    userEmail,
                    freshTicket.getPurchasePrice()
            );

            OutboxEvent outboxEvent = OutboxEvent.builder()
                    .aggregateType(AGGREGATE_TYPE_TICKET)
                    .aggregateId(freshTicket.getId())
                    .eventType(OutboxEventType.TICKET_REFUNDED)
                    .payloadJson(serializePayload(refundedPayload))
                    .status(OutboxStatus.PENDING)
                    .priority(0)
                    .build();
            outboxEventRepository.save(outboxEvent);

            log.info("Refund finalized in DB for ticket [{}], seat [{}], outbox [TICKET_REFUNDED]",
                    freshTicket.getId(), freshTicket.getSeatId());
        });

        return releasedSeatIdRef.get();
    }

    /**
     * Outbox olay yükünü JSON metnine serileştirir; hata durumunda fail-secure olarak
     * {@link BaseException} fırlatarak aktif kısa transaction'ı geri alır.
     *
     * @param payload serileştirilecek olay yükü
     * @return JSON dizesi
     */
    private String serializePayload(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            log.error("Fail-Secure: Failed to serialize TicketRefundedEventPayload", ex);
            throw new BaseException(MessageType.GENERAL_EXCEPTION);
        }
    }

    /**
     * Ödeme ağ geçidinden dönen hata mesajının işlemin daha önce iade edildiğini ("already refunded")
     * belirtip belirtmediğini kontrol eder (savunmacı retry idempotency koruması).
     *
     * @param message hata mesajı
     * @return daha önce iade edilmiş anlamına geliyorsa {@code true}, aksi halde {@code false}
     */
    private boolean isAlreadyRefundedMessage(String message) {
        if (isBlank(message)) {
            return false;
        }
        String normalizedEn = message.toLowerCase(Locale.ROOT);
        String normalizedTr = message.toLowerCase(Locale.forLanguageTag("tr"));
        return normalizedEn.contains("already refunded")
                || normalizedEn.contains("already been refunded")
                || normalizedEn.contains("already_refunded")
                || normalizedTr.contains("daha önce iade");
    }

    /**
     * İşleme hatasında geçici {@code PROCESSING} kilidini temizler; Redis'in kendisi erişilemezse
     * bile ilk fırlatılan kök istisnanın bastırılmamasını sağlar.
     *
     * @param outboxEventId olayın tekil {@code X-Outbox-Event-Id} değeri
     * @param originalError temizliği tetikleyen kök hata
     */
    private void safeReleaseOnFailure(String outboxEventId, Throwable originalError) {
        try {
            idempotencyService.releaseOnFailure(CONSUMER_GROUP, outboxEventId);
        } catch (RuntimeException releaseEx) {
            // Redis kendisi çökmüşse bile ilk fırlatılan kök istisnanın bastırılmaması gerekir.
            log.warn("Failed to release refund idempotency lock for outboxEventId={} after error '{}': {}",
                    outboxEventId, originalError.getMessage(), releaseEx.getMessage());
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
