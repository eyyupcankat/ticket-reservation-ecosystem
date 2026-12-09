package com.eyyupcankat.ticketreservation.seat.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.lock.DistributedLockService;
import com.eyyupcankat.ticketreservation.common.lock.DistributedLockServiceImpl;
import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.mapper.SeatMapper;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.mockito.Mockito;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

/**
 * Koltuk kilitleme motorunun yüksek eşzamanlılık (Concurrency & Race Condition)
 * entegrasyon testi.
 *
 * <p><b>Test Senaryosu:</b>
 * 10 bağımsız iş parçacığı (thread), aynı anda aynı koltuğu kilitlemek (Hold Lock) için yarışır.
 * İki kademeli kilit mimarimiz sayesinde:
 * <ul>
 *   <li>Tam olarak <b>1 thread</b> kilidi başarıyla alabilmelidir.</li>
 *   <li>Kalan <b>9 thread</b> ise kilit alınamadığı (acquisition failed) veya koltuk zaten kilitli
 *       olduğu için fail-secure olarak engellenmelidir.</li>
 * </ul>
 */
@DisplayName("SeatLockService Concurrency Integration Tests")
class SeatLockConcurrencyIntegrationTest {

    private RedissonClient redissonClient;
    private DistributedLockService distributedLockService;
    private SeatRepository seatRepository;
    private SeatLockService seatLockService;

    private UUID seatId;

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
            redissonClient.getKeys().count(); // Redis bağlantı testi

            distributedLockService = new DistributedLockServiceImpl(redissonClient);

            seatRepository = Mockito.mock(SeatRepository.class);
            SeatMapper seatMapper = Mappers.getMapper(SeatMapper.class);

            seatId = UUID.randomUUID();
            Seat seat = Seat.builder()
                    .eventId(UUID.randomUUID())
                    .seatCode("VIP-01")
                    .price(BigDecimal.valueOf(500))
                    .status(SeatStatus.AVAILABLE)
                    .version(0L)
                    .build();
            seat.setId(seatId);
            seat.initSeatState();

            given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));
            given(seatRepository.save(any(Seat.class))).willAnswer(inv -> inv.getArgument(0));

            SeatLockTransactionDelegate transactionDelegate = new SeatLockTransactionDelegate(seatRepository);
            seatLockService = new SeatLockServiceImpl(
                    transactionDelegate,
                    distributedLockService,
                    redissonClient,
                    seatRepository,
                    seatMapper
            );

        } catch (Exception e) {
            Assumptions.abort("Yerel Redis konteyneri (localhost:6379) aktif değil. Entegrasyon testi atlandı. (docker compose up -d redis)");
        }
    }

    @AfterEach
    void tearDown() {
        if (redissonClient != null && !redissonClient.isShutdown()) {
            redissonClient.getKeys().delete("lock:seat:" + seatId, "hold:seat:" + seatId);
            redissonClient.shutdown();
        }
    }

    @Test
    @DisplayName("Eşzamanlı 10 thread aynı anda aynı koltuğu kilitlemeye çalıştığında tam olarak 1 thread başarılı olmalı")
    void lockSeat_When10ThreadsCompeteSimultaneously_OnlyOneShouldSucceed() throws InterruptedException {
        int threadCount = 10;
        ExecutorService executorService = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch finishLatch = new CountDownLatch(threadCount);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);

        for (int i = 0; i < threadCount; i++) {
            UUID randomUserId = UUID.randomUUID();
            executorService.submit(() -> {
                try {
                    startLatch.await(); // Tüm thread'ler aynı mikro-saniyede başlar
                    SeatResponseDto response = seatLockService.lockSeat(seatId, randomUserId);
                    if (response != null && SeatStatus.LOCKED.equals(response.getStatus())) {
                        successCount.incrementAndGet();
                    }
                } catch (BaseException ex) {
                    if (ex.getMessageType() == MessageType.DISTRIBUTED_LOCK_ACQUISITION_FAILED
                            || ex.getMessageType() == MessageType.SEAT_ALREADY_LOCKED_BY_OTHER) {
                        conflictCount.incrementAndGet();
                    }
                } catch (Exception ignored) {
                } finally {
                    finishLatch.countDown();
                }
            });
        }

        startLatch.countDown(); // Tabanca ateşlendi
        boolean completed = finishLatch.await(10, TimeUnit.SECONDS);
        executorService.shutdown();

        assertThat(completed).isTrue();
        assertThat(successCount.get()).isEqualTo(1);
        assertThat(conflictCount.get()).isEqualTo(threadCount - 1);
    }
}
