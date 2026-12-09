package com.eyyupcankat.ticketreservation.seat.scheduler;

import com.eyyupcankat.ticketreservation.common.lock.DistributedLockService;
import com.eyyupcankat.ticketreservation.seat.service.SeatLockService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.client.RedisException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("SeatLockExpirationScheduler Unit Tests")
class SeatLockExpirationSchedulerTest {

    private static final String SCHEDULER_LOCK_KEY = "lock:scheduler:seat-expiration";

    @Mock
    private SeatLockService seatLockService;

    @Mock
    private DistributedLockService distributedLockService;

    @InjectMocks
    private SeatLockExpirationScheduler scheduler;

    @Test
    @DisplayName("GIVEN leader lock acquired WHEN cleanupExpiredSeatLocks runs THEN invokes releaseExpiredLocks and unlocks in finally")
    void cleanupExpiredSeatLocks_WhenLeaderLockAcquired_ShouldInvokeServiceAndUnlock() {
        given(distributedLockService.tryLock(SCHEDULER_LOCK_KEY, 0L, 50_000L)).willReturn(true);
        given(seatLockService.releaseExpiredLocks()).willReturn(3);

        scheduler.cleanupExpiredSeatLocks();

        verify(seatLockService).releaseExpiredLocks();
        verify(distributedLockService).unlock(SCHEDULER_LOCK_KEY);
    }

    @Test
    @DisplayName("GIVEN leader lock NOT acquired WHEN cleanupExpiredSeatLocks runs THEN skips releaseExpiredLocks and does not unlock")
    void cleanupExpiredSeatLocks_WhenLeaderLockNotAcquired_ShouldSkipExecution() {
        given(distributedLockService.tryLock(SCHEDULER_LOCK_KEY, 0L, 50_000L)).willReturn(false);

        scheduler.cleanupExpiredSeatLocks();

        verify(seatLockService, never()).releaseExpiredLocks();
        verify(distributedLockService, never()).unlock(anyString());
    }

    @Test
    @DisplayName("GIVEN RedisException during tryLock WHEN cleanupExpiredSeatLocks runs THEN handles cleanly without crashing")
    void cleanupExpiredSeatLocks_WhenRedisExceptionOnTryLock_ShouldHandleCleanly() {
        given(distributedLockService.tryLock(SCHEDULER_LOCK_KEY, 0L, 50_000L))
                .willThrow(new RedisException("Redis unreachable"));

        assertThatCode(() -> scheduler.cleanupExpiredSeatLocks()).doesNotThrowAnyException();

        verify(seatLockService, never()).releaseExpiredLocks();
        verify(distributedLockService, never()).unlock(anyString());
    }

    @Test
    @DisplayName("GIVEN RedisException during releaseExpiredLocks WHEN cleanupExpiredSeatLocks runs THEN handles cleanly and still attempts unlock")
    void cleanupExpiredSeatLocks_WhenRedisExceptionDuringRelease_ShouldHandleCleanlyAndUnlock() {
        given(distributedLockService.tryLock(SCHEDULER_LOCK_KEY, 0L, 50_000L)).willReturn(true);
        given(seatLockService.releaseExpiredLocks()).willThrow(new RedisException("Redis timeout"));
        doThrow(new RedisException("Unlock failed")).when(distributedLockService).unlock(SCHEDULER_LOCK_KEY);

        assertThatCode(() -> scheduler.cleanupExpiredSeatLocks()).doesNotThrowAnyException();

        verify(seatLockService).releaseExpiredLocks();
        verify(distributedLockService).unlock(SCHEDULER_LOCK_KEY);
    }
}
