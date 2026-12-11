package com.eyyupcankat.ticketreservation.ticket.scheduler;

import com.eyyupcankat.ticketreservation.common.lock.DistributedLockService;
import com.eyyupcankat.ticketreservation.ticket.service.StalePendingTicketService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.client.RedisException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Uzun süredir {@code PENDING} statüsünde asılı kalmış zombi bilet kayıtlarını periyodik olarak
 * temizleyen dağıtık lider kilitli zamanlayıcı bileşeni (Leader-Only Scheduler).
 *
 * <p><b>Mimarideki Rolü ve Tasarım İlkeleri:</b>
 * <ul>
 *   <li><b>Tek Sorumluluk (SRP) &amp; Bağımlılık Tersine Çevirme (DIP):</b> Bu bileşen yalnızca
 *       zamanlama, dağıtık lider kilidi edinme/bırakma ve Redis hata yönetiminden sorumludur;
 *       tüm Keyset Pagination ve per-ticket temizleme iş mantığı {@link StalePendingTicketService}
 *       arayüzüne devredilir.</li>
 *   <li><b>Çoklu Instance Lider Seçimi (Non-Blocking Leader Election):</b> Yatay ölçeklenmiş
 *       (multi-pod) ortamlarda tüm pod'ların aynı zombi {@code PENDING} biletlere eşzamanlı
 *       saldırıp mükerrer mutabakat alarmı üretmesini önlemek için {@link DistributedLockService}
 *       üzerinden {@code waitTime=0} ile tekil lider kilidi alınır. Kilidi alamayan diğer pod'lar
 *       turu sessizce atlar.</li>
 *   <li><b>Dayanıklılık (Resilience):</b> Redis kesintisi sırasında {@link RedisException} temiz
 *       biçimde yakalanıp loglanır; Spring scheduler iş parçacığının çökmesi engellenir.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StalePendingTicketScheduler {

    static final String LOCK_KEY = "lock:scheduler:stale-pending-tickets";

    // waitTime=0: Kilidi başka bir pod zaten aldıysa beklemek yerine bu turu anında atla (non-blocking leader election).
    static final long WAIT_TIME_MS = 0L;

    // leaseTime=60s: Temizlik sırasında pod aniden çökerse (SIGKILL/OOM) kilidin sonsuza dek
    // asılı kalmasını (deadlock) önleyen güvenli kiralama üst sınırı.
    static final long LEASE_TIME_MS = 60_000L;

    private final StalePendingTicketService stalePendingTicketService;
    private final DistributedLockService distributedLockService;

    /**
     * Önceki çalışma tamamlandıktan varsayılan olarak 5 dakika ({@code 300000 ms}) sonra
     * tetiklenerek dağıtık lider kilidi altında zombi {@code PENDING} bilet temizliğini çalıştırır.
     *
     * <p><b>İş Akışı:</b>
     * <ol>
     *   <li>{@value #LOCK_KEY} anahtarı için non-blocking ({@code waitTime=0}, {@code leaseTime=60000ms})
     *       dağıtık lider kilidi denenir.</li>
     *   <li>Kilit alınamazsa başka bir uygulama örneğinin temizliği yürüttüğü varsayılır ve metod
     *       DEBUG logu ile erken sonlanır.</li>
     *   <li>Kilit alınırsa {@link StalePendingTicketService#cleanupStalePendingTickets()} çağrılır ve
     *       iptal edilen kayıt sayısı loglanır.</li>
     *   <li>Redis kesintisinde {@link RedisException} yakalanır; kilit alındıysa {@code finally}
     *       bloğunda her koşulda güvenli biçimde serbest bırakılır.</li>
     * </ol>
     */
    @Scheduled(fixedDelayString = "${app.scheduler.stale-pending-tickets-delay-ms:300000}")
    public void cleanupStalePendingTickets() {
        boolean lockAcquired = false;
        try {
            lockAcquired = distributedLockService.tryLock(LOCK_KEY, WAIT_TIME_MS, LEASE_TIME_MS);
            if (!lockAcquired) {
                log.debug("StalePendingTicketScheduler skipped: another instance holds leader lock [{}]",
                        LOCK_KEY);
                return;
            }

            log.debug("StalePendingTicketScheduler triggered with leader lock [{}]: scanning for stale PENDING tickets...",
                    LOCK_KEY);
            int cancelledCount = stalePendingTicketService.cleanupStalePendingTickets();
            if (cancelledCount > 0) {
                log.warn("StalePendingTicketScheduler finished: [{}] stale PENDING ticket(s) cancelled and flagged for manual reconciliation",
                        cancelledCount);
            }
        } catch (RedisException ex) {
            // Redis erişilemez olduğunda scheduler thread'inin gürültülü stack-trace ile kesintiye uğramasını engelle.
            log.error("StalePendingTicketScheduler encountered Redis error while processing leader lock [{}]",
                    LOCK_KEY, ex);
        } finally {
            if (lockAcquired) {
                try {
                    distributedLockService.unlock(LOCK_KEY);
                } catch (Exception ex) {
                    log.error("StalePendingTicketScheduler failed to release leader lock [{}]",
                            LOCK_KEY, ex);
                }
            }
        }
    }
}
