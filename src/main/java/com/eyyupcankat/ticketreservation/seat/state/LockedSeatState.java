package com.eyyupcankat.ticketreservation.seat.state;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import lombok.extern.slf4j.Slf4j;

/**
 * Koltuğun bir kullanıcı tarafından satın alma süreci için geçici kilitlendiği somut durum sınıfı (LOCKED).
 *
 * <p><b>İşleyiş ve Geçiş Kuralları:</b>
 * <ul>
 *   <li>{@link #releaseLock(Seat)}: Zaman aşımı (TTL) veya kullanıcı iptali durumunda kilit bırakılır → {@link AvailableSeatState}.</li>
 *   <li>{@link #sell(Seat)}: Ödeme başarıyla tamamlandığında koltuk kesin olarak satılır → {@link SoldSeatState}.</li>
 *   <li>Geçersiz İşlemler: Kilitli bir koltuk tekrar kilitlenemez, bloke edilemez, doğrudan bloke kaldırılamaz
 *       veya iade için serbest bırakılamaz. Bu durumlarda fail-secure olarak
 *       {@link MessageType#INVALID_SEAT_STATE_TRANSITION} fırlatılır.</li>
 * </ul>
 */
@Slf4j
public class LockedSeatState implements SeatState {

    @Override
    public void lock(Seat seat) {
        log.warn("Fail-Secure: Seat [id={}] is already LOCKED", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.LOCKED);
    }

    @Override
    public void releaseLock(Seat seat) {
        log.info("Seat [id={}] lock released, transitioning to AVAILABLE", seat.getId());
        seat.transitionTo(new AvailableSeatState());
    }

    @Override
    public void sell(Seat seat) {
        log.info("Seat [id={}] purchase confirmed, transitioning to SOLD", seat.getId());
        seat.transitionTo(new SoldSeatState());
    }

    @Override
    public void block(Seat seat) {
        log.warn("Fail-Secure: Cannot block seat [id={}] while it is LOCKED by a purchaser", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.BLOCKED);
    }

    @Override
    public void unblock(Seat seat) {
        log.warn("Fail-Secure: Cannot unblock seat [id={}] because it is currently LOCKED", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.AVAILABLE);
    }

    /**
     * Geçici kilitli durumdaki bir koltuk satılmadığı için iade serbest bırakma işlemi geçersizdir;
     * fail-secure olarak reddedilir.
     *
     * @param seat iade serbest bırakma denenmekte olan koltuk entity nesnesi
     * @throws BaseException {@link MessageType#INVALID_SEAT_STATE_TRANSITION}
     */
    @Override
    public void releaseForRefund(Seat seat) {
        log.warn("Fail-Secure: Cannot release seat [id={}] for refund because it is currently LOCKED", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.AVAILABLE);
    }

    @Override
    public SeatStatus getStatus() {
        return SeatStatus.LOCKED;
    }
}

