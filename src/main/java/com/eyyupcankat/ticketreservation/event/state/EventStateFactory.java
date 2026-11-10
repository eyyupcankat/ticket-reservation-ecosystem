package com.eyyupcankat.ticketreservation.event.state;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;

/**
 * {@link EventStatus} enum değerine karşılık gelen somut {@link EventState} durum nesnesini
 * üreten fabrika sınıfı (Factory Pattern).
 *
 * <p><b>Mimarideki Rolü:</b>
 * JPA veritabanından bir etkinlik okunduğunda (örneğin {@code @PostLoad} anında),
 * etkinliğin durum makinesini mevcut statüsüne göre ayağa kaldırır.
 */
public final class EventStateFactory {

    private EventStateFactory() {
        // Utility / Factory class instantiation prevention
    }

    /**
     * Verilen {@link EventStatus} için uygun somut {@link EventState} uygulamasını döner.
     *
     * @param status etkinlik enum statüsü
     * @return ilgili durum nesnesi
     * @throws BaseException status {@code null} veya tanımsız ise fail-secure fırlatılır
     */
    public static EventState from(EventStatus status) {
        if (status == null) {
            throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION, "Event status cannot be null when determining state");
        }

        return switch (status) {
            case DRAFT -> new DraftEventState();
            case PUBLISHED -> new PublishedEventState();
            case SUSPENDED -> new SuspendedEventState();
            case CANCELLED -> new CancelledEventState();
            case COMPLETED -> new CompletedEventState();
        };
    }
}

