package com.eyyupcankat.ticketreservation.common.lock;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link DistributedLockServiceImpl} için çoklu iş parçacığı (Multi-threaded)
 * yarış durumu (Race Condition) entegrasyon testleri.
 *
 * <p><b>Test Senaryosu:</b>
 * 10 farklı iş parçacığı (thread), aynı anda aynı dağıtık kilit anahtarını (lockKey)
 * almaya çalışır. Redisson kilit mekanizması sayesinde kritik bölgeye aynı anda
 * <b>yalnızca 1 thread</b> girebilmeli; kilidi alamayan diğer 9 thread ise
 * fail-secure olarak {@link MessageType#DISTRIBUTED_LOCK_ACQUISITION_FAILED} almalıdır.
 */
@DisplayName("DistributedLockService Concurrency Integration Tests")
class DistributedLockIntegrationTest {

    private RedissonClient redissonClient;
    private DistributedLockService distributedLockService;

    @BeforeEach
    void setUp() {
        try {
            Config config = new Config();
            config.useSingleServer()
                    .setAddress("redis://localhost:6379")
                    .setConnectTimeout(2000)
                    .setTimeout(2000)
                    .setRetryAttempts(1);

            redissonClient = Redisson.create(config);
            // Redis bağlantısını test etme
            redissonClient.getKeys().count();
            distributedLockService = new DistributedLockServiceImpl(redissonClient);
        } catch (Exception e) {
            Assumptions.abort("Yerel Redis konteyneri (localhost:6379) aktif değil. Entegrasyon testi atlandı. (Başlatmak için: docker compose up -d redis)");
        }
    }

    @AfterEach
    void tearDown() {
        if (redissonClient != null && !redissonClient.isShutdown()) {
            redissonClient.shutdown();
        }
    }

    @Test
    @DisplayName("Eşzamanlı 10 thread aynı anda kilidi almaya çalıştığında tam olarak 1 thread başarılı olmalı, 9'u DISTRIBUTED_LOCK_ACQUISITION_FAILED almalı")
    void executeWithLock_When10ThreadsCompeteSimultaneously_OnlyOneShouldAcquireLock() throws InterruptedException {
        int threadCount = 10;
        String lockKey = "lock:integration:seat:" + UUID.randomUUID();

        ExecutorService executorService = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch endLatch = new CountDownLatch(threadCount);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger lockAcquisitionFailedCount = new AtomicInteger(0);

        for (int i = 0; i < threadCount; i++) {
            executorService.submit(() -> {
                try {
                    // Tüm thread'lerin başlangıç kapısında hazır beklediğini bildir ve yarışı bekle
                    readyLatch.countDown();
                    startLatch.await();

                    // waitTime: 50ms (Kısa bekleme süresi, kilit boşalmazsa hemen fail olsun)
                    // leaseTime: 2000ms
                    distributedLockService.executeWithLock(lockKey, 50L, 2000L, () -> {
                        successCount.incrementAndGet();
                        // Kritik bölgede yeterli süre tutarak diğer tüm thread'lerin 50ms waitTime içinde fail olmasını sağlama
                        try {
                            Thread.sleep(300);
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                        }
                        return null;
                    });
                } catch (BaseException e) {
                    if (MessageType.DISTRIBUTED_LOCK_ACQUISITION_FAILED.equals(e.getMessageType())) {
                        lockAcquisitionFailedCount.incrementAndGet();
                    }
                } catch (Exception ignored) {
                } finally {
                    endLatch.countDown();
                }
            });
        }

        // Tüm thread'lerin kapıda hazır olmasını bekle, ardından yarışı aynı anda başlat
        assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
        startLatch.countDown();
        // Tüm thread'lerin tamamlanmasını bekle
        boolean completedInTime = endLatch.await(5, TimeUnit.SECONDS);

        executorService.shutdown();

        assertThat(completedInTime).isTrue();
        // 10 thread'den tam olarak 1 tanesi kilidi almalı, diğer 9'u DISTRIBUTED_LOCK_ACQUISITION_FAILED almalıdır!
        assertThat(successCount.get()).isEqualTo(1);
        assertThat(lockAcquisitionFailedCount.get()).isEqualTo(threadCount - 1);

        // Kilit tamamen serbest bırakıldıktan sonra yeni bir thread'in kilidi başarıyla alabildiğinin doğrulanması
        boolean canAcquireAgain = distributedLockService.tryLock(lockKey, 500L, 1000L);
        assertThat(canAcquireAgain).isTrue();
        distributedLockService.unlock(lockKey);
    }
}
