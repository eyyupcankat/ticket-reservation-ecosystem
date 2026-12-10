package com.eyyupcankat.ticketreservation.notification.kafka;

import com.eyyupcankat.ticketreservation.notification.email.EmailSenderService;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.AuthOtpRequestedEventPayload;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.PaymentCompensationFailedEventPayload;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.RefundSurgeAlertEventPayload;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.TicketPurchasedEventPayload;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.TicketRefundedEventPayload;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

/**
 * Bildirim ve operasyonel uyarı Kafka topic'lerini dinleyen ana tüketici servisi.
 *
 * <p><b>Mimarideki Rolü ve Tasarım İlkeleri:</b>
 * <ul>
 *   <li><b>Kapsam İzolasyonu:</b> Yalnızca bildirim/uyarı üreten 5 topic'i dinler
 *       ({@code ticket-purchased}, {@code ticket-refunded}, {@code auth-otp-requested},
 *       {@code refund-surge-alert}, {@code payment-compensation-failed}). İade orkestrasyonu
 *       yapan {@code ticket-refund-requested} topic'i bu servisin sorumluluğunda değildir.</li>
 *   <li><b>İki Aşamalı Dağıtık Idempotency:</b> {@link KafkaConsumerIdempotencyService}
 *       üzerinden önce {@code PROCESSING} kilidi (60 sn TTL) alınır; iş mantığı başarıyla
 *       tamamlandığında {@code DONE} (24 saat TTL) olarak işaretlenir. Herhangi bir hata
 *       durumunda {@code releaseOnFailure} ile kilit serbest bırakılarak {@code DefaultErrorHandler}
 *       yeniden denemelerinin bloklanması önlenir.</li>
 *   <li><b>Poison-Pill Koruması:</b> Eksik {@code X-Outbox-Event-Id} başlığı, geçersiz JSON
 *       veya eksik zorunlu alanlar {@link NonRetryableKafkaMessageException} ile sarmalanır;
 *       böylece yeniden denenmeden doğrudan {@code *.DLT} topic'ine yönlendirilir.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationConsumerService {

    /**
     * Bildirim tüketicisinin Kafka consumer group ve Redis idempotency namespace kimliği.
     */
    public static final String CONSUMER_GROUP = "notification-consumer-group";

    private static final String TOPIC_TICKET_PURCHASED = "ticket-purchased";
    private static final String TOPIC_TICKET_REFUNDED = "ticket-refunded";
    private static final String TOPIC_AUTH_OTP_REQUESTED = "auth-otp-requested";
    private static final String TOPIC_REFUND_SURGE_ALERT = "refund-surge-alert";
    private static final String TOPIC_PAYMENT_COMPENSATION_FAILED = "payment-compensation-failed";

    private final KafkaConsumerIdempotencyService idempotencyService;
    private final EmailSenderService emailSenderService;
    private final ObjectMapper objectMapper;

    /**
     * Bilet satın alma başarı olayını tüketir ve kullanıcıya onay e-postası gönderir.
     *
     * @param payload       JSON formatındaki {@link TicketPurchasedEventPayload} gövdesi
     * @param outboxEventId deduplication için zorunlu {@code X-Outbox-Event-Id} başlığı
     */
    @KafkaListener(
            topics = TOPIC_TICKET_PURCHASED,
            groupId = CONSUMER_GROUP,
            containerFactory = "kafkaListenerContainerFactory"
    )
    public void onTicketPurchased(
            @Payload(required = false) String payload,
            @Header(name = KafkaEventProducerService.HEADER_OUTBOX_EVENT_ID, required = false) String outboxEventId) {
        processWithIdempotency(outboxEventId, TOPIC_TICKET_PURCHASED, () -> {
            TicketPurchasedEventPayload event = deserialize(payload, TicketPurchasedEventPayload.class, TOPIC_TICKET_PURCHASED);
            if (event.ticketId() == null || isBlank(event.userEmail())) {
                throw new NonRetryableKafkaMessageException(
                        "Missing required fields (ticketId/userEmail) in TicketPurchasedEventPayload");
            }
            String subject = "Ticket Purchase Confirmation - " + safeText(event.eventName());
            String body = "Your ticket " + event.ticketId()
                    + " (seat " + safeText(event.seatCode()) + ") for event '"
                    + safeText(event.eventName()) + "' is confirmed. Amount: " + event.purchasePrice();
            emailSenderService.sendEmail(event.userEmail(), subject, body);
        });
    }

    /**
     * Bilet iade tamamlandı olayını tüketir ve kullanıcıya iade bilgilendirme e-postası gönderir.
     *
     * @param payload       JSON formatındaki {@link TicketRefundedEventPayload} gövdesi
     * @param outboxEventId deduplication için zorunlu {@code X-Outbox-Event-Id} başlığı
     */
    @KafkaListener(
            topics = TOPIC_TICKET_REFUNDED,
            groupId = CONSUMER_GROUP,
            containerFactory = "kafkaListenerContainerFactory"
    )
    public void onTicketRefunded(
            @Payload(required = false) String payload,
            @Header(name = KafkaEventProducerService.HEADER_OUTBOX_EVENT_ID, required = false) String outboxEventId) {
        processWithIdempotency(outboxEventId, TOPIC_TICKET_REFUNDED, () -> {
            TicketRefundedEventPayload event = deserialize(payload, TicketRefundedEventPayload.class, TOPIC_TICKET_REFUNDED);
            if (event.ticketId() == null || isBlank(event.userEmail())) {
                throw new NonRetryableKafkaMessageException(
                        "Missing required fields (ticketId/userEmail) in TicketRefundedEventPayload");
            }
            String subject = "Ticket Refund Processed - " + safeText(event.eventName());
            String body = "Refund of " + event.refundAmount()
                    + " for ticket " + event.ticketId()
                    + " ('" + safeText(event.eventName()) + "') has been processed.";
            emailSenderService.sendEmail(event.userEmail(), subject, body);
        });
    }

    /**
     * Kimlik doğrulama OTP talep olayını tüketir ve kullanıcıya tek kullanımlık doğrulama kodu gönderir.
     *
     * @param payload       JSON formatındaki {@link AuthOtpRequestedEventPayload} gövdesi
     * @param outboxEventId deduplication için zorunlu {@code X-Outbox-Event-Id} başlığı
     */
    @KafkaListener(
            topics = TOPIC_AUTH_OTP_REQUESTED,
            groupId = CONSUMER_GROUP,
            containerFactory = "kafkaListenerContainerFactory"
    )
    public void onAuthOtpRequested(
            @Payload(required = false) String payload,
            @Header(name = KafkaEventProducerService.HEADER_OUTBOX_EVENT_ID, required = false) String outboxEventId) {
        processWithIdempotency(outboxEventId, TOPIC_AUTH_OTP_REQUESTED, () -> {
            AuthOtpRequestedEventPayload event = deserialize(payload, AuthOtpRequestedEventPayload.class, TOPIC_AUTH_OTP_REQUESTED);
            if (isBlank(event.email()) || isBlank(event.otpCode())) {
                throw new NonRetryableKafkaMessageException(
                        "Missing required fields (email/otpCode) in AuthOtpRequestedEventPayload");
            }
            String subject = "Your Verification Code";
            String body = "Verification purpose: " + safeText(event.purpose()) + ". Code: " + event.otpCode();
            emailSenderService.sendEmail(event.email(), subject, body);
        });
    }

    /**
     * Anormal iade artışı uyarısı olayını tüketir ve sistem yöneticisine operasyonel alarm gönderir.
     *
     * @param payload       JSON formatındaki {@link RefundSurgeAlertEventPayload} gövdesi
     * @param outboxEventId deduplication için zorunlu {@code X-Outbox-Event-Id} başlığı
     */
    @KafkaListener(
            topics = TOPIC_REFUND_SURGE_ALERT,
            groupId = CONSUMER_GROUP,
            containerFactory = "kafkaListenerContainerFactory"
    )
    public void onRefundSurgeAlert(
            @Payload(required = false) String payload,
            @Header(name = KafkaEventProducerService.HEADER_OUTBOX_EVENT_ID, required = false) String outboxEventId) {
        processWithIdempotency(outboxEventId, TOPIC_REFUND_SURGE_ALERT, () -> {
            RefundSurgeAlertEventPayload event = deserialize(payload, RefundSurgeAlertEventPayload.class, TOPIC_REFUND_SURGE_ALERT);
            if (event.eventId() == null) {
                throw new NonRetryableKafkaMessageException(
                        "Missing required field (eventId) in RefundSurgeAlertEventPayload");
            }
            String subject = "Refund Surge Alert - " + safeText(event.eventName());
            String body = "High refund ratio detected for eventId=" + event.eventId()
                    + " (" + safeText(event.eventName()) + "), organizerId=" + event.organizerId()
                    + ", sold=" + event.totalSoldTickets()
                    + ", refunded=" + event.refundedTickets()
                    + ", ratio=" + event.refundRatio();
            emailSenderService.sendAdminAlert(subject, body);
        });
    }

    /**
     * Ödeme telafi (compensation) hatası olayını tüketir, kritik hata logu üretir ve
     * sistem yöneticisine acil müdahale uyarısı gönderir.
     *
     * @param payload       JSON formatındaki {@link PaymentCompensationFailedEventPayload} gövdesi
     * @param outboxEventId deduplication için zorunlu {@code X-Outbox-Event-Id} başlığı
     */
    @KafkaListener(
            topics = TOPIC_PAYMENT_COMPENSATION_FAILED,
            groupId = CONSUMER_GROUP,
            containerFactory = "kafkaListenerContainerFactory"
    )
    public void onPaymentCompensationFailed(
            @Payload(required = false) String payload,
            @Header(name = KafkaEventProducerService.HEADER_OUTBOX_EVENT_ID, required = false) String outboxEventId) {
        processWithIdempotency(outboxEventId, TOPIC_PAYMENT_COMPENSATION_FAILED, () -> {
            PaymentCompensationFailedEventPayload event = deserialize(
                    payload, PaymentCompensationFailedEventPayload.class, TOPIC_PAYMENT_COMPENSATION_FAILED);
            if (event.ticketId() == null) {
                throw new NonRetryableKafkaMessageException(
                        "Missing required field (ticketId) in PaymentCompensationFailedEventPayload");
            }
            log.error(
                    "CRITICAL: Payment compensation failed: ticketId={}, seatId={}, userId={}, paymentTransId={}, reason={}",
                    event.ticketId(),
                    event.seatId(),
                    event.userId(),
                    safeText(event.paymentTransId()),
                    safeText(event.reason())
            );
            String subject = "CRITICAL: Payment Compensation Failed - Ticket " + event.ticketId();
            String body = "Manual intervention required. ticketId=" + event.ticketId()
                    + ", seatId=" + event.seatId()
                    + ", userId=" + event.userId()
                    + ", paymentTransId=" + safeText(event.paymentTransId())
                    + ", reason=" + safeText(event.reason());
            emailSenderService.sendAdminAlert(subject, body);
        });
    }

    /**
     * Tüm dinleyici metotları için ortak iki aşamalı idempotency, hata temizleme ve
     * poison-pill yönetim akışını yürütür.
     *
     * @param outboxEventId olayın tekil {@code X-Outbox-Event-Id} başlık değeri
     * @param topic         mesajın okunduğu Kafka topic adı
     * @param processor     topic'e özgü deserialize, doğrulama ve bildirim iş mantığı
     */
    private void processWithIdempotency(String outboxEventId, String topic, ThrowingProcessor processor) {
        if (isBlank(outboxEventId)) {
            throw new NonRetryableKafkaMessageException("Missing X-Outbox-Event-Id header for topic: " + topic);
        }

        if (!idempotencyService.tryAcquireProcessing(CONSUMER_GROUP, outboxEventId)) {
            log.info("Skipping duplicate or in-progress Kafka message: topic={}, outboxEventId={}",
                    topic, outboxEventId);
            return;
        }

        try {
            processor.process();
            idempotencyService.markProcessed(CONSUMER_GROUP, outboxEventId);
        } catch (JsonProcessingException ex) {
            safeReleaseOnFailure(outboxEventId, ex);
            throw new NonRetryableKafkaMessageException("Invalid JSON payload for topic: " + topic, ex);
        } catch (RuntimeException | Error ex) {
            safeReleaseOnFailure(outboxEventId, ex);
            throw ex;
        }
    }

    private <T> T deserialize(String payload, Class<T> targetType, String topic) throws JsonProcessingException {
        if (isBlank(payload)) {
            throw new NonRetryableKafkaMessageException("Empty payload for topic: " + topic);
        }
        return objectMapper.readValue(payload, targetType);
    }

    private void safeReleaseOnFailure(String outboxEventId, Throwable originalError) {
        try {
            idempotencyService.releaseOnFailure(CONSUMER_GROUP, outboxEventId);
        } catch (RuntimeException releaseEx) {
            // Redis kendisi çökmüşse bile ilk fırlatılan kök istisnanın bastırılmaması gerekir.
            log.warn("Failed to release idempotency lock for outboxEventId={} after error '{}': {}",
                    outboxEventId, originalError.getMessage(), releaseEx.getMessage());
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String safeText(String value) {
        return value != null ? value : "N/A";
    }

    @FunctionalInterface
    private interface ThrowingProcessor {
        void process() throws JsonProcessingException;
    }
}
