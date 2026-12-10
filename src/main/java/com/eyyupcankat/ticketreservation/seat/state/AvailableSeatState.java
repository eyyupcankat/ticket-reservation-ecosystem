package com.eyyupcankat.ticketreservation.seat.state;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import lombok.extern.slf4j.Slf4j;

/**
 * Koltuğun boşa/satışa uygun olduğunu belirten somut durum sınıfı (AVAILABLE).
 *
 * <p><b>İşleyiş ve Geçiş Kuralları:</b>
 * <ul>
 *   <li>{@link #lock(Seat)}: Koltuk geçici rezervasyon için kilitlenir → {@link LockedSeatState}.</li>
 *   <li>{@link #block(Seat)}: Koltuk organizatör/admin tarafından kullanıma kapatılır → {@link BlockedSeatState}.</li>
 *   <li>Geçersiz İşlemler: Satış (kilitlenmeden doğrudan satış yapılamaz), kilit kaldırma, bloke açma veya
 *       iade kaynaklı serbest bırakma işlemleri fail-secure olarak
 *       {@link MessageType#INVALID_SEAT_STATE_TRANSITION} fırlatır.</li>
 * </ul>
 */
@Slf4j
public class AvailableSeatState implements SeatState {

    @Override
    public void lock(Seat seat) {
        log.info("Seat [id={}] transitioning from AVAILABLE to LOCKED", seat.getId());
        seat.transitionTo(new LockedSeatState());
    }

    @Override
    public void releaseLock(Seat seat) {
        log.warn("Fail-Secure: Cannot release lock on seat [id={}] because it is currently AVAILABLE", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.AVAILABLE);
    }

    @Override
    public void sell(Seat seat) {
        log.warn("Fail-Secure: Cannot directly sell seat [id={}] without locking first", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.SOLD);
    }

    @Override
    public void block(Seat seat) {
        log.info("Seat [id={}] transitioning from AVAILABLE to BLOCKED", seat.getId());
        seat.transitionTo(new BlockedSeatState());
    }

    @Override
    public void unblock(Seat seat) {
        log.warn("Fail-Secure: Cannot unblock seat [id={}] because it is not BLOCKED", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.AVAILABLE);
    }

    /**
     * Müsait durumdaki bir koltuk için iade serbest bırakma işlemi geçersizdir; fail-secure olarak reddedilir.
     *
     * @param seat iade serbest bırakma denenmekte olan koltuk entity nesnesi
     * @throws BaseException {@link MessageType#INVALID_SEAT_STATE_TRANSITION}
     */
    @Override
    public void releaseForRefund(Seat seat) {
        log.warn("Fail-Secure: Cannot release seat [id={}] for refund because it is currently AVAILABLE", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.AVAILABLE);
    }

    @Override
    public SeatStatus getStatus() {
        return SeatStatus.AVAILABLE;
    }
}

