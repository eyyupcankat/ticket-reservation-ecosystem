package com.eyyupcankat.ticketreservation.seat.scheduler;

import com.eyyupcankat.ticketreservation.common.lock.DistributedLockService;
import com.eyyupcankat.ticketreservation.seat.service.SeatLockService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.client.RedisException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Süresi dolmuş geçici koltuk kilitlerini (Hold Lock) periyodik olarak temizleyen
 * dağıtık lider kilitli asenkron çöp toplayıcı poller (Dual-Defense Scheduler).
 *
 * <p><b>Mimarideki Rolü:</b>
 * <ul>
 *   <li><b>Zombie Lock Koruması:</b> Kullanıcı ödeme ekranına geçip koltuğu 10 dakikalığına kilitledikten sonra
 *       tarayıcıyı kapatırsa veya ödeme yapmazsa, koltuğun sonsuza kadar LOCKED kalmasını önler.</li>
 *   <li><b>Çoklu Instance Lider Seçimi (Distributed Leader Lock):</b> Yatay ölçeklenmiş (multi-pod)
 *       ortamlarda aynı dakika başında tüm sunucuların aynı süresi dolmuş koltuklara eşzamanlı saldırmasını
 *       (thundering herd) önlemek için {@link DistributedLockService} üzerinden {@code waitTime=0} ile
 *       tekil lider kilidi alınır. Kilidi alamayan diğer pod'lar sessizce o turu atlar.</li>
 *   <li><b>Dayanıklılık (Resilience):</b> Redis kesintisi sırasında {@link RedisException} temiz biçimde
 *       yakalanıp loglanır; scheduler thread'inin gürültülü stack-trace ile çökmesi engellenir.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SeatLockExpirationScheduler {

    private static final String SCHEDULER_LOCK_KEY = "lock:scheduler:seat-expiration";

    // waitTime=0: Kilidi başka bir pod zaten aldıysa beklemek yerine bu turu anında atla (non-blocking leader election).
    private static final long WAIT_TIME_MS = 0L;

    // leaseTime=50s: 60 saniyelik cron periyodundan ve 40 saniyelik batch yürütme üst sınırından
    // güvenli biçimde ayrışarak ölü pod durumunda kilidin bir sonraki turdan önce otomatik düşmesini sağlar.
    private static final long LEASE_TIME_MS = 50_000L;

    private final SeatLockService seatLockService;
    private final DistributedLockService distributedLockService;

    /**
     * Her dakika başında ("0 * * * * *") tetiklenerek dağıtık lider kilidi altında
     * süresi dolmuş koltuk kilitlerini serbest bırakır.
     *
     * <p>İş Akışı:
     * 1. {@code lock:scheduler:seat-expiration} anahtarı için non-blocking ({@code waitTime=0}) kilit denenir.
     * 2. Kilit alınamazsa başka bir uygulama örneğinin temizliği yürüttüğü varsayılır ve metod DEBUG logu ile sonlanır.
     * 3. Kilit alınırsa {@link SeatLockService#releaseExpiredLocks()} çalıştırılır ve {@code finally} bloğunda
     *    kilit güvenli şekilde serbest bırakılır.
     */
    @Scheduled(cron = "0 * * * * *")
    public void cleanupExpiredSeatLocks() {
        boolean lockAcquired = false;
        try {
            lockAcquired = distributedLockService.tryLock(SCHEDULER_LOCK_KEY, WAIT_TIME_MS, LEASE_TIME_MS);
            if (!lockAcquired) {
                log.debug("SeatLockExpirationScheduler skipped: another instance holds leader lock [{}]",
                        SCHEDULER_LOCK_KEY);
                return;
            }

            log.debug("SeatLockExpirationScheduler triggered with leader lock [{}]: scanning for expired seat locks...",
                    SCHEDULER_LOCK_KEY);
            int releasedCount = seatLockService.releaseExpiredLocks();
            if (releasedCount > 0) {
                log.info("SeatLockExpirationScheduler finished: [{}] seat locks were expired and returned to AVAILABLE",
                        releasedCount);
            }
        } catch (RedisException ex) {
            log.error("SeatLockExpirationScheduler encountered Redis error while processing lock [{}]",
                    SCHEDULER_LOCK_KEY, ex);
        } finally {
            if (lockAcquired) {
                try {
                    distributedLockService.unlock(SCHEDULER_LOCK_KEY);
                } catch (Exception ex) {
                    log.error("SeatLockExpirationScheduler failed to release leader lock [{}]",
                            SCHEDULER_LOCK_KEY, ex);
                }
            }
        }
    }
}
