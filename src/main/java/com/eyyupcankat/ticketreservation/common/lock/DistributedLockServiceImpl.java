package com.eyyupcankat.ticketreservation.common.lock;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * {@link DistributedLockService} arayüzünün Redisson tabanlı kurumsal implementasyonu.
 *
 * <p><b>Mimari Prensipler ve Fail-Secure İstisna Yönetimi:</b>
 * <ul>
 *   <li><b>Reentrant Lock:</b> Aynı iş parçacığı içerisinde iç içe kilit çağrılarını deadlock üretmeden destekler.</li>
 *   <li><b>Katı Parametre Doğrulaması (Fail-Secure):</b> Geçersiz veya boş kilit anahtarlarında (null/blank) ya da
 *       hatalı zamanlama parametrelerinde (negatif bekleme veya sıfır/negatif lease süresi) sessizce devam edilmez;
 *       doğrudan {@link MessageType#INVALID_LOCK_PARAMETER} fırlatılır.</li>
 *   <li><b>Güvenli ve Katı Kilit Bırakma:</b> {@link #unlock(String)} çağrıldığında, kilit mevcut iş parçacığı tarafından
 *       tutulmuyorsa veya süresi dolmuşsa işlem sessizce yutulmaz; fail-secure olarak
 *       {@link MessageType#DISTRIBUTED_LOCK_RELEASE_FAILED} fırlatılır.</li>
 *   <li><b>Farklılaştırılmış İstisna Tipleri:</b>
 *     <ul>
 *       <li>Kilit bekleme süresi aşımında: {@link MessageType#DISTRIBUTED_LOCK_ACQUISITION_FAILED} (HTTP 409 Conflict).</li>
 *       <li>Thread kesintiye uğradığında: {@link MessageType#DISTRIBUTED_LOCK_INTERRUPTED} (HTTP 500).</li>
 *       <li>Yetkisiz veya geçersiz kilit serbest bırakma girişiminde: {@link MessageType#DISTRIBUTED_LOCK_RELEASE_FAILED} (HTTP 409 Conflict).</li>
 *     </ul>
 *   </li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DistributedLockServiceImpl implements DistributedLockService {

    private final RedissonClient redissonClient;

    /**
     * Belirtilen anahtar için dağıtık kilit almayı dener.
     *
     * @param lockKey     Kilit anahtarı (boş veya null olamaz).
     * @param waitTimeMs  Maksimum bekleme süresi (ms, >= 0).
     * @param leaseTimeMs Kilit tutulma süresi (ms, > 0).
     * @return Kilit başarıyla alındıysa {@code true}, bekleme süresi aşımında alınamadıysa {@code false}.
     * @throws BaseException Parametreler geçersizse (INVALID_LOCK_PARAMETER) veya thread kesilirse (DISTRIBUTED_LOCK_INTERRUPTED).
     */
    @Override
    public boolean tryLock(String lockKey, long waitTimeMs, long leaseTimeMs) {
        validateLockParameters(lockKey, waitTimeMs, leaseTimeMs);

        RLock lock = redissonClient.getLock(lockKey);
        try {
            boolean acquired = lock.tryLock(waitTimeMs, leaseTimeMs, TimeUnit.MILLISECONDS);
            if (acquired) {
                log.debug("Distributed lock acquired for key=[{}]", lockKey);
            } else {
                log.warn("Could not acquire distributed lock for key=[{}] within waitTimeMs=[{}]", lockKey, waitTimeMs);
            }
            return acquired;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Fail-Secure: Thread was interrupted while waiting for lock key=[{}]", lockKey, e);
            throw new BaseException(MessageType.DISTRIBUTED_LOCK_INTERRUPTED, lockKey);
        }
    }

    /**
     * Belirtilen anahtara ait dağıtık kilidi serbest bırakır.
     *
     * <p><b>Fail-Secure Kuralı:</b> Kilit mevcut thread tarafından tutulmuyorsa veya süresi dolmuşsa
     * sessizce geçilmez; {@link MessageType#DISTRIBUTED_LOCK_RELEASE_FAILED} fırlatılır.
     *
     * @param lockKey Kilit anahtarı.
     * @throws BaseException Kilit mevcut thread'e ait değilse veya bırakma sırasında hata oluşursa.
     */
    @Override
    public void unlock(String lockKey) {
        validateLockKey(lockKey);

        RLock lock = redissonClient.getLock(lockKey);
        if (!lock.isHeldByCurrentThread()) {
            log.warn("Fail-Secure: Cannot release lock key=[{}] because it is not held by the current thread or already expired", lockKey);
            throw new BaseException(MessageType.DISTRIBUTED_LOCK_RELEASE_FAILED, lockKey);
        }

        try {
            lock.unlock();
            log.debug("Distributed lock successfully released for key=[{}]", lockKey);
        } catch (IllegalMonitorStateException e) {
            log.error("Fail-Secure: Illegal monitor state while unlocking key=[{}]", lockKey, e);
            throw new BaseException(MessageType.DISTRIBUTED_LOCK_RELEASE_FAILED, lockKey);
        }
    }

    /**
     * Belirtilen kritik iş mantığını dağıtık kilit güvencesi altında çalıştırır.
     *
     * @param <T>         Dönüş tipi.
     * @param lockKey     Kilit anahtarı.
     * @param waitTimeMs  Kilit bekleme süresi (ms).
     * @param leaseTimeMs Kilit tutulma süresi (ms).
     * @param task        Yürütülecek görev (null olamaz).
     * @return Görevin ürettiği sonuç değeri.
     * @throws BaseException Kilit alınamazsa (DISTRIBUTED_LOCK_ACQUISITION_FAILED) veya kesilirse (DISTRIBUTED_LOCK_INTERRUPTED).
     */
    @Override
    public <T> T executeWithLock(String lockKey, long waitTimeMs, long leaseTimeMs, Supplier<T> task) {
        validateLockParameters(lockKey, waitTimeMs, leaseTimeMs);
        if (task == null) {
            throw new BaseException(MessageType.INVALID_LOCK_PARAMETER, "Task must not be null");
        }

        RLock lock = redissonClient.getLock(lockKey);
        boolean acquired;
        try {
            acquired = lock.tryLock(waitTimeMs, leaseTimeMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Fail-Secure: Thread was interrupted while waiting for lock key=[{}]", lockKey, e);
            throw new BaseException(MessageType.DISTRIBUTED_LOCK_INTERRUPTED, lockKey);
        }

        if (!acquired) {
            log.warn("Fail-Secure: Could not acquire distributed lock for key=[{}] within waitTimeMs=[{}]", lockKey, waitTimeMs);
            throw new BaseException(MessageType.DISTRIBUTED_LOCK_ACQUISITION_FAILED, lockKey, waitTimeMs);
        }

        try {
            log.debug("Executing task under distributed lock key=[{}]", lockKey);
            return task.get();
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
                log.debug("Distributed lock released in finally block for key=[{}]", lockKey);
            }
        }
    }

    /**
     * Geriye değer döndürmeyen (void) kritik görevi dağıtık kilit altında çalıştırır.
     *
     * @param lockKey     Kilit anahtarı.
     * @param waitTimeMs  Kilit bekleme süresi (ms).
     * @param leaseTimeMs Kilit tutulma süresi (ms).
     * @param task        Yürütülecek void görev.
     */
    @Override
    public void executeWithLock(String lockKey, long waitTimeMs, long leaseTimeMs, Runnable task) {
        if (task == null) {
            throw new BaseException(MessageType.INVALID_LOCK_PARAMETER, "Task must not be null");
        }
        executeWithLock(lockKey, waitTimeMs, leaseTimeMs, () -> {
            task.run();
            return null;
        });
    }

    /**
     * Kilit anahtarı geçerlilik kontrolü.
     */
    private void validateLockKey(String lockKey) {
        if (lockKey == null || lockKey.isBlank()) {
            throw new BaseException(MessageType.INVALID_LOCK_PARAMETER, "Lock key must not be null or blank");
        }
    }

    /**
     * Kilit parametreleri bütünlük kontrolü.
     */
    private void validateLockParameters(String lockKey, long waitTimeMs, long leaseTimeMs) {
        validateLockKey(lockKey);
        if (waitTimeMs < 0) {
            throw new BaseException(MessageType.INVALID_LOCK_PARAMETER, "Wait time must be non-negative (waitTimeMs >= 0)");
        }
        if (leaseTimeMs <= 0) {
            throw new BaseException(MessageType.INVALID_LOCK_PARAMETER, "Lease time must be strictly positive (leaseTimeMs > 0)");
        }
    }
}
