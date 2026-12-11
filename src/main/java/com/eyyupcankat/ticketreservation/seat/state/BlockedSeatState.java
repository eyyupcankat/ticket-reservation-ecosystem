package com.eyyupcankat.ticketreservation.seat.state;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import lombok.extern.slf4j.Slf4j;

/**
 * Koltuğun idari olarak (organizatör veya admin tarafından) bloke edildiğini belirten somut durum sınıfı (BLOCKED).
 *
 * <p><b>İşleyiş ve Geçiş Kuralları:</b>
 * <ul>
 *   <li>{@link #unblock(Seat)}: Bloke idari olarak kaldırıldığında koltuk tekrar müsait duruma geçer → {@link AvailableSeatState}.</li>
 *   <li>Geçersiz İşlemler: Bloke altındaki bir koltuk kilitlenemez, satılamaz, kilidi açılamaz, tekrar bloke
 *       edilemez veya iade için serbest bırakılamaz. Bu durumlarda fail-secure olarak
 *       {@link MessageType#INVALID_SEAT_STATE_TRANSITION} fırlatılır.</li>
 * </ul>
 */
@Slf4j
public class BlockedSeatState implements SeatState {

    @Override
    public void lock(Seat seat) {
        log.warn("Fail-Secure: Cannot lock seat [id={}] because it is currently BLOCKED", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.LOCKED);
    }

    @Override
    public void releaseLock(Seat seat) {
        log.warn("Fail-Secure: Cannot release lock on seat [id={}] because it is BLOCKED", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.AVAILABLE);
    }

    @Override
    public void sell(Seat seat) {
        log.warn("Fail-Secure: Cannot sell seat [id={}] because it is BLOCKED", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.SOLD);
    }

    @Override
    public void block(Seat seat) {
        log.warn("Fail-Secure: Seat [id={}] is already BLOCKED", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.BLOCKED);
    }

    @Override
    public void unblock(Seat seat) {
        log.info("Seat [id={}] unblocked, transitioning to AVAILABLE", seat.getId());
        seat.transitionTo(new AvailableSeatState());
    }

    /**
     * İdari olarak bloke edilmiş bir koltuk için iade serbest bırakma işlemi geçersizdir;
     * fail-secure olarak reddedilir.
     *
     * @param seat iade serbest bırakma denenmekte olan koltuk entity nesnesi
     * @throws BaseException {@link MessageType#INVALID_SEAT_STATE_TRANSITION}
     */
    @Override
    public void releaseForRefund(Seat seat) {
        log.warn("Fail-Secure: Cannot release seat [id={}] for refund because it is currently BLOCKED", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.AVAILABLE);
    }

    @Override
    public SeatStatus getStatus() {
        return SeatStatus.BLOCKED;
    }
}

