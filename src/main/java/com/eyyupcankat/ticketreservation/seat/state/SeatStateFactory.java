package com.eyyupcankat.ticketreservation.seat.state;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;

/**
 * {@link SeatStatus} enum değerine karşılık gelen somut {@link SeatState} nesnesini
 * üreten fabrika sınıfı (Factory Pattern).
 *
 * <p><b>Mimarideki Rolü:</b>
 * JPA veritabanından bir koltuk okunduğunda (örneğin {@code @PostLoad} anında),
 * koltuğun durumunu ilgili State Pattern nesnesiyle ayağa kaldırır.
 */
public final class SeatStateFactory {

    private SeatStateFactory() {
        // Utility / Factory class instantiation prevention
    }

    /**
     * Verilen {@link SeatStatus} için uygun somut {@link SeatState} uygulamasını döner.
     *
     * @param status koltuk enum statüsü
     * @return ilgili durum nesnesi
     * @throws BaseException status {@code null} veya tanımsız ise fail-secure fırlatılır
     */
    public static SeatState from(SeatStatus status) {
        if (status == null) {
            throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION, "Seat status cannot be null when determining state");
        }

        return switch (status) {
            case AVAILABLE -> new AvailableSeatState();
            case LOCKED -> new LockedSeatState();
            case SOLD -> new SoldSeatState();
            case BLOCKED -> new BlockedSeatState();
        };
    }
}

