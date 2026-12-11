package com.eyyupcankat.ticketreservation.seat.state;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import lombok.extern.slf4j.Slf4j;

/**
 * Koltuğun satıldığını temsil eden somut durum sınıfı (SOLD).
 *
 * <p><b>İşleyiş ve Geçiş Kuralları:</b>
 * <ul>
 *   <li>{@link #releaseForRefund(Seat)}: Kontrollü bilet iade / iptal koreografisi kapsamında satılmış koltuğu
 *       tekrar satışa açar → {@link AvailableSeatState} ({@code SOLD -> AVAILABLE}).</li>
 *   <li>Geçersiz İşlemler: Satılmış bir koltuk üzerinde doğrudan {@code lock}, {@code releaseLock}, {@code sell},
 *       {@code block} veya {@code unblock} işlemleri yapılamaz; bu çağrılarda fail-secure olarak
 *       {@link MessageType#INVALID_SEAT_STATE_TRANSITION} fırlatılır.</li>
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

    /**
     * Bilet iade koreografisi (Refund Choreography) tamamlandığında satılmış koltuğu kontrollü olarak
     * tekrar müsait duruma ({@code SOLD -> AVAILABLE}) geçirir.
     *
     * <p>Yalnızca satılmış durumdaki koltuklar için izin verilen bu geçiş, normal kilit bırakma
     * ({@link #releaseLock(Seat)}) işleminden bilinçli olarak ayrıştırılmıştır; böylece standart
     * TTL/kilit akışlarının satılmış koltukları yanlışlıkla serbest bırakması engellenir.
     *
     * @param seat iade sonucunda serbest bırakılacak koltuk entity nesnesi
     */
    @Override
    public void releaseForRefund(Seat seat) {
        log.info("Seat [id={}] released for refund, transitioning from SOLD to AVAILABLE", seat.getId());
        seat.transitionTo(new AvailableSeatState());
    }

    @Override
    public SeatStatus getStatus() {
        return SeatStatus.SOLD;
    }
}

