package com.eyyupcankat.ticketreservation.ticket.enums;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.ErrorMessage;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Transactional Outbox deseninde desteklenen tüm domain olay tiplerini ve bunların
 * Apache Kafka topic eşlemelerini tip-güvenli (type-safe) olarak tanımlayan enum.
 *
 * <p><b>Mimarideki Rolü ve Tasarım Kararları:</b>
 * <ul>
 *   <li><b>Merkezi Topic Yönlendirmesi (Single Source of Truth):</b> Serbest metin ({@code String})
 *       event ve topic isimlerinin servis katmanında yazım hatasına (typo) yol açmasını önler;
 *       her olay kendi Kafka topic adını deterministik olarak taşır.</li>
 *   <li><b>Hassas Veri Maskeleme ({@code sensitivePayload}):</b> 2FA OTP kodları gibi hassas
 *       içerik taşıyan olaylar {@code sensitivePayload = true} olarak işaretlenir. Outbox Poller,
 *       bu tür kayıtlar Kafka'ya başarıyla iletildikten ({@code SENT}) sonra veritabanındaki
 *       {@code payload_json} alanını {@code "[REDACTED]"} ile maskeleyebilir (KVKK/güvenlik).</li>
 *   <li><b>Fail-Secure Dönüşüm:</b> Veritabanından veya dış katmandan tanınmayan bir olay adı
 *       geldiğinde sessizce varsayılan bir topic'e yönlendirmek yerine {@link BaseException}
 *       ({@link MessageType#UNKNOWN_OUTBOX_EVENT_TYPE}) fırlatılır.</li>
 * </ul>
 */
public enum OutboxEventType {

    TICKET_PURCHASED("TicketPurchasedEvent", "ticket-purchased", false),
    TICKET_REFUND_REQUESTED("TicketRefundRequestedEvent", "ticket-refund-requested", false),
    TICKET_REFUNDED("TicketRefundedEvent", "ticket-refunded", false),
    AUTH_OTP_REQUESTED("AuthOtpRequestedEvent", "auth-otp-requested", true),
    REFUND_SURGE_ALERT("RefundSurgeAlertEvent", "refund-surge-alert", false),
    PAYMENT_COMPENSATION_FAILED("PaymentCompensationFailedEvent", "payment-compensation-failed", false);

    // O(1) tersine arama (eventName -> OutboxEventType) için sınıf yükleme anında oluşturulan değiştirilemez harita.
    private static final Map<String, OutboxEventType> BY_EVENT_NAME = Collections.unmodifiableMap(
            Arrays.stream(values())
                    .collect(Collectors.toMap(OutboxEventType::getEventName, Function.identity()))
    );

    private final String eventName;
    private final String topicName;
    private final boolean sensitivePayload;

    OutboxEventType(String eventName, String topicName, boolean sensitivePayload) {
        this.eventName = eventName;
        this.topicName = topicName;
        this.sensitivePayload = sensitivePayload;
    }

    /**
     * Veritabanında ({@code outbox_events.event_type}) ve Kafka {@code X-Event-Type} başlığında
     * saklanan standart domain olay adını döndürür.
     *
     * @return olayın standart metin adı (örn. {@code "TicketPurchasedEvent"})
     */
    public String getEventName() {
        return eventName;
    }

    /**
     * Bu olayın yayınlanacağı hedef Apache Kafka topic adını döndürür.
     *
     * @return Kafka topic adı (örn. {@code "ticket-purchased"})
     */
    public String getTopicName() {
        return topicName;
    }

    /**
     * Olayın JSON gövdesinin (payload) OTP gibi hassas veri içerip içermediğini belirtir.
     * {@code true} dönen olaylar Kafka'ya başarıyla iletildikten sonra DB'de maskelenmelidir.
     *
     * @return payload hassas veri içeriyorsa {@code true}, aksi halde {@code false}
     */
    public boolean isSensitivePayload() {
        return sensitivePayload;
    }

    /**
     * Veritabanından veya dış kaynaktan gelen olay adını ilgili {@link OutboxEventType}
     * sabitine dönüştürür.
     *
     * <p><b>Fail-Secure Kuralı:</b> {@code eventName} null, boş veya sistemde tanımlı olmayan
     * bir değerse asla varsayılan bir değer dönülmez; doğrudan
     * {@link MessageType#UNKNOWN_OUTBOX_EVENT_TYPE} ile {@link BaseException} fırlatılır.
     *
     * @param eventName çözümlenecek domain olay adı (örn. {@code "TicketPurchasedEvent"})
     * @return eşleşen {@link OutboxEventType} enum sabiti
     * @throws BaseException olay adı null, boş veya desteklenmeyen bir değerse
     */
    public static OutboxEventType fromEventName(String eventName) {
        if (eventName == null || eventName.isBlank()) {
            throw new BaseException(new ErrorMessage(MessageType.UNKNOWN_OUTBOX_EVENT_TYPE, eventName));
        }

        OutboxEventType resolved = BY_EVENT_NAME.get(eventName);
        if (resolved == null) {
            throw new BaseException(new ErrorMessage(MessageType.UNKNOWN_OUTBOX_EVENT_TYPE, eventName));
        }
        return resolved;
    }
}
