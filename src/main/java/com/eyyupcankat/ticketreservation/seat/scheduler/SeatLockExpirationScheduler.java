package com.eyyupcankat.ticketreservation.seat.scheduler;

import com.eyyupcankat.ticketreservation.seat.service.SeatLockService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Süresi dolmuş geçici koltuk kilitlerini (Hold Lock) periyodik olarak temizleyen
 * asenkron çöp toplayıcı poller (Dual-Defense Scheduler).
 *
 * <p><b>Mimarideki Rolü:</b>
 * <ul>
 *   <li>Kullanıcı ödeme ekranına geçip koltuğu 10 dakikalığına kilitledikten sonra
 *       tarayıcıyı kapatırsa veya ödeme yapmazsa, koltuğun sonsuza kadar LOCKED kalmasını
 *       önler (Zombie Lock Koruması).</li>
 *   <li>Sistemde milisaniye hassasiyetinde <i>Lazy Expiration</i> kontrolü bulunsa da,
 *       hiç tıklanmayan veya sorgulanmayan koltukların veritabanı bütünlüğünü korumak adına
 *       bu scheduler periyodik olarak arka plan temizliğini yürütür.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SeatLockExpirationScheduler {

    private final SeatLockService seatLockService;

    /**
     * Her dakika başında ("0 * * * * *") tetiklenerek süresi dolmuş kilitleri serbest bırakır.
     */
    @Scheduled(cron = "0 * * * * *")
    public void cleanupExpiredSeatLocks() {
        log.debug("SeatLockExpirationScheduler triggered: scanning for expired seat locks...");
        int releasedCount = seatLockService.releaseExpiredLocks();
        if (releasedCount > 0) {
            log.info("SeatLockExpirationScheduler finished: [{}] seat locks were expired and returned to AVAILABLE", releasedCount);
        }
    }
}
