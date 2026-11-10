package com.eyyupcankat.ticketreservation.seat.state;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import lombok.extern.slf4j.Slf4j;

/**
 * Koltuğun nihai olarak satıldığını temsil eden terminal/değişmez (Immutable) somut durum sınıfı (SOLD).
 *
 * <p><b>İşleyiş ve Geçiş Kuralları:</b>
 * <ul>
 *   <li>Satılmış bir koltuk üzerinde doğrudan durum değişikliği (lock, releaseLock, sell, block, unblock)
 *       kesinlikle yapılamaz.</li>
 *   <li>Herhangi bir doğrudan geçiş çağrısında fail-secure olarak {@link MessageType#INVALID_SEAT_STATE_TRANSITION} fırlatılır.</li>
 *   <li>Koltuk iadesi yalnızca Aşama 5'teki bilet iade ve iptal yaşam döngüsü (Saga) üzerinden kontrollü işletilir.</li>
 * </ul>
 */
@Slf4j
public class SoldSeatState implements SeatState {

    @Override
    public void lock(Seat seat) {
        log.warn("Fail-Secure: Cannot lock seat [id={}] because it is permanently SOLD", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.LOCKED);
    }

    @Override
    public void releaseLock(Seat seat) {
        log.warn("Fail-Secure: Cannot release lock on seat [id={}] because it is SOLD", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.AVAILABLE);
    }

    @Override
    public void sell(Seat seat) {
        log.warn("Fail-Secure: Seat [id={}] is already SOLD", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.SOLD);
    }

    @Override
    public void block(Seat seat) {
        log.warn("Fail-Secure: Cannot block seat [id={}] because it is SOLD", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.BLOCKED);
    }

    @Override
    public void unblock(Seat seat) {
        log.warn("Fail-Secure: Cannot unblock seat [id={}] because it is SOLD", seat.getId());
        throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, getStatus(), SeatStatus.AVAILABLE);
    }

    @Override
    public SeatStatus getStatus() {
        return SeatStatus.SOLD;
    }
}

