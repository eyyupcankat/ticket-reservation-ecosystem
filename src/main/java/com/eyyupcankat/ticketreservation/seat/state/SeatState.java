package com.eyyupcankat.ticketreservation.seat.state;

import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;

/**
 * Koltuk durum makinesi (Seat Finite State Machine) arayüzü (State Pattern).
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * <ul>
 *   <li>Koltuk rezervasyon ve satın alma akışında spagetti {@code if-else} veya karmaşık {@code switch-case}
 *       yapılarını engeller (Single Responsibility & Open-Closed Principle).</li>
 *   <li>Koltuk statü geçiş kurallarını (Available, Locked, Sold, Blocked) ayrı somut sınıflara
 *       dağıtarak geçersiz durum geçişlerinde fail-secure hata fırlatılmasını garanti eder.</li>
 * </ul>
 */
public interface SeatState {

    /**
     * Koltuğu geçici olarak kilitler (Örn: Bilet satın alma sepetine eklendiğinde).
     *
     * @param seat durumu değiştirilecek koltuk entity nesnesi
     */
    void lock(Seat seat);

    /**
     * Koltuk üzerindeki geçici kilidi kaldırarak tekrar müsait duruma getirir (Örn: TTL süresi dolduğunda).
     *
     * @param seat kilidi kaldırılacak koltuk entity nesnesi
     */
    void releaseLock(Seat seat);

    /**
     * Koltuğun satışını tamamlar (Örn: Ödeme başarılı olduğunda terminal durum).
     *
     * @param seat satışı kesinleştirilecek koltuk entity nesnesi
     */
    void sell(Seat seat);

    /**
     * Koltuğu organizatör veya admin tarafından kullanıma kapatır/bloke eder.
     *
     * @param seat bloke edilecek koltuk entity nesnesi
     */
    void block(Seat seat);

    /**
     * Bloke edilmiş koltuğun blokesini kaldırarak tekrar satışa uygun hale getirir.
     *
     * @param seat blokesi kaldırılacak koltuk entity nesnesi
     */
    void unblock(Seat seat);

    /**
     * Satılmış ({@link SeatStatus#SOLD}) bir koltuğu kontrollü bilet iade süreci (Refund Choreography)
     * kapsamında serbest bırakarak tekrar satışa uygun ({@link SeatStatus#AVAILABLE}) duruma geçirir.
     *
     * <p><b>Mimarideki Rolü ve Akış:</b>
     * <ul>
     *   <li>Yalnızca {@link SoldSeatState} bu geçişe izin verir ({@code SOLD -> AVAILABLE}).</li>
     *   <li>Diğer tüm durumlarda ({@code AVAILABLE}, {@code LOCKED}, {@code BLOCKED}) fail-secure
     *       olarak {@link com.eyyupcankat.ticketreservation.common.exception.MessageType#INVALID_SEAT_STATE_TRANSITION}
     *       fırlatılarak hatalı/yetkisiz durum geçişi engellenir.</li>
     * </ul>
     *
     * @param seat iade nedeniyle serbest bırakılacak koltuk entity nesnesi
     */
    void releaseForRefund(Seat seat);

    /**
     * Bu durum nesnesinin temsil ettiği {@link SeatStatus} enum karşılığını döner.
     *
     * @return koltuk durum enum değeri
     */
    SeatStatus getStatus();
}

