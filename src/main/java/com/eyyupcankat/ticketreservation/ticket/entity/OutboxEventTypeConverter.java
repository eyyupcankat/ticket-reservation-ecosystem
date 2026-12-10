package com.eyyupcankat.ticketreservation.ticket.entity;

import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * {@link OutboxEventType} enum'ı ile PostgreSQL {@code outbox_events.event_type} ({@code VARCHAR(100)})
 * kolonu arasındaki JPA dönüşümünü yöneten özel {@link AttributeConverter} bileşeni.
 *
 * <p><b>Neden {@code @Enumerated(EnumType.STRING)} Yerine {@link AttributeConverter} Seçildi?</b>
 * <ul>
 *   <li><b>Domain/Şema Uyumluluğu:</b> {@code @Enumerated(EnumType.STRING)} veritabanına Java enum
 *       sabit adını ({@code "TICKET_PURCHASED"}) yazar. Oysa sistem sözleşmesi ve dış tüketiciler
 *       PascalCase domain olay adını ({@code "TicketPurchasedEvent"}) bekler. Bu converter,
 *       Java tarafında tip güvenliğini korurken DB'de standart {@code eventName} değerini saklar.</li>
 *   <li><b>Fail-Secure Okuma:</b> Veritabanında bozuk veya desteklenmeyen bir {@code event_type}
 *       kaydıyla karşılaşılırsa {@link OutboxEventType#fromEventName(String)} üzerinden açıkça
 *       {@code BaseException (UNKNOWN_OUTBOX_EVENT_TYPE)} fırlatılarak sessiz hata yutulması önlenir.</li>
 * </ul>
 */
@Converter
public class OutboxEventTypeConverter implements AttributeConverter<OutboxEventType, String> {

    /**
     * Java {@link OutboxEventType} enum sabitini veritabanına yazılacak domain olay adına çevirir.
     *
     * @param attribute entity üzerindeki {@link OutboxEventType} değeri (null olabilir)
     * @return veritabanına yazılacak {@code eventName} metni veya attribute null ise {@code null}
     */
    @Override
    public String convertToDatabaseColumn(OutboxEventType attribute) {
        return attribute == null ? null : attribute.getEventName();
    }

    /**
     * Veritabanından okunan {@code event_type} metnini tip-güvenli {@link OutboxEventType}
     * enum sabitine çevirir.
     *
     * @param dbData veritabanındaki {@code event_type} kolon değeri (null olabilir)
     * @return eşleşen {@link OutboxEventType} sabiti veya dbData null ise {@code null}
     * @throws com.eyyupcankat.ticketreservation.common.exception.BaseException tanınmayan bir DB değeri gelirse
     */
    @Override
    public OutboxEventType convertToEntityAttribute(String dbData) {
        return dbData == null ? null : OutboxEventType.fromEventName(dbData);
    }
}
