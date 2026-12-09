package com.eyyupcankat.ticketreservation.common.lock;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * {@link DistributedLockServiceImpl} için kapsamlı JUnit 5 + Mockito Unit Testleri.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("DistributedLockService Unit Tests")
class DistributedLockServiceTest {

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RLock lock;

    @InjectMocks
    private DistributedLockServiceImpl lockService;

    private final String lockKey = "lock:seat:123e4567-e89b-12d3-a456-426614174000";

    @Nested
    @DisplayName("tryLock Metot Testleri")
    class TryLockTests {

        @Test
        @DisplayName("tryLock: Kilit başarıyla alındığında true dönmeli")
        void tryLock_WhenAcquisitionSucceeds_ShouldReturnTrue() throws InterruptedException {
            given(redissonClient.getLock(lockKey)).willReturn(lock);
            given(lock.tryLock(100L, 500L, TimeUnit.MILLISECONDS)).willReturn(true);

            boolean result = lockService.tryLock(lockKey, 100L, 500L);

            assertThat(result).isTrue();
            verify(lock).tryLock(100L, 500L, TimeUnit.MILLISECONDS);
        }

        @Test
        @DisplayName("tryLock: Kilit belirlenen sürede alınamazsa false dönmeli")
        void tryLock_WhenAcquisitionFails_ShouldReturnFalse() throws InterruptedException {
            given(redissonClient.getLock(lockKey)).willReturn(lock);
            given(lock.tryLock(100L, 500L, TimeUnit.MILLISECONDS)).willReturn(false);

            boolean result = lockService.tryLock(lockKey, 100L, 500L);

            assertThat(result).isFalse();
            verify(lock).tryLock(100L, 500L, TimeUnit.MILLISECONDS);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "\t", "\n"})
        @DisplayName("tryLock: Geçersiz lockKey verildiğinde INVALID_LOCK_PARAMETER fırlatmalı")
        void tryLock_WhenInvalidLockKey_ShouldThrowInvalidLockParameter(String invalidKey) {
            assertThatThrownBy(() -> lockService.tryLock(invalidKey, 100L, 500L))
                    .isInstanceOf(BaseException.class)
                    .hasFieldOrPropertyWithValue("messageType", MessageType.INVALID_LOCK_PARAMETER);
        }

        @Test
        @DisplayName("tryLock: Negatif waitTimeMs veya sıfır/negatif leaseTimeMs verildiğinde INVALID_LOCK_PARAMETER fırlatmalı")
        void tryLock_WhenInvalidTimingParameters_ShouldThrowInvalidLockParameter() {
            assertThatThrownBy(() -> lockService.tryLock(lockKey, -1L, 500L))
                    .isInstanceOf(BaseException.class)
                    .hasFieldOrPropertyWithValue("messageType", MessageType.INVALID_LOCK_PARAMETER);

            assertThatThrownBy(() -> lockService.tryLock(lockKey, 100L, 0L))
                    .isInstanceOf(BaseException.class)
                    .hasFieldOrPropertyWithValue("messageType", MessageType.INVALID_LOCK_PARAMETER);

            assertThatThrownBy(() -> lockService.tryLock(lockKey, 100L, -50L))
                    .isInstanceOf(BaseException.class)
                    .hasFieldOrPropertyWithValue("messageType", MessageType.INVALID_LOCK_PARAMETER);
        }

        @Test
        @DisplayName("tryLock: Thread kesintiye uğrarsa DISTRIBUTED_LOCK_INTERRUPTED fırlatmalı")
        void tryLock_WhenInterrupted_ShouldThrowDistributedLockInterrupted() throws InterruptedException {
            given(redissonClient.getLock(lockKey)).willReturn(lock);
            given(lock.tryLock(100L, 500L, TimeUnit.MILLISECONDS)).willThrow(new InterruptedException("Interrupted"));

            assertThatThrownBy(() -> lockService.tryLock(lockKey, 100L, 500L))
                    .isInstanceOf(BaseException.class)
                    .hasFieldOrPropertyWithValue("messageType", MessageType.DISTRIBUTED_LOCK_INTERRUPTED);

            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            Thread.interrupted(); // Test sonrası thread interrupt temizliği
        }
    }

    @Nested
    @DisplayName("unlock Metot Testleri")
    class UnlockTests {

        @Test
        @DisplayName("unlock: Kilit mevcut iş parçacığı tarafından tutuluyorsa kilit serbest bırakılmalı")
        void unlock_WhenHeldByCurrentThread_ShouldUnlock() {
            given(redissonClient.getLock(lockKey)).willReturn(lock);
            given(lock.isHeldByCurrentThread()).willReturn(true);

            lockService.unlock(lockKey);

            verify(lock).unlock();
        }

        @Test
        @DisplayName("unlock: Kilit mevcut iş parçacığında değilse Fail-Secure DISTRIBUTED_LOCK_RELEASE_FAILED fırlatmalı")
        void unlock_WhenNotHeldByCurrentThread_ShouldThrowDistributedLockReleaseFailed() {
            given(redissonClient.getLock(lockKey)).willReturn(lock);
            given(lock.isHeldByCurrentThread()).willReturn(false);

            assertThatThrownBy(() -> lockService.unlock(lockKey))
                    .isInstanceOf(BaseException.class)
                    .hasFieldOrPropertyWithValue("messageType", MessageType.DISTRIBUTED_LOCK_RELEASE_FAILED);

            verify(lock, never()).unlock();
        }

        @Test
        @DisplayName("unlock: unlock sırasında IllegalMonitorStateException oluşursa Fail-Secure DISTRIBUTED_LOCK_RELEASE_FAILED fırlatmalı")
        void unlock_WhenIllegalMonitorStateException_ShouldThrowDistributedLockReleaseFailed() {
            given(redissonClient.getLock(lockKey)).willReturn(lock);
            given(lock.isHeldByCurrentThread()).willReturn(true);
            doThrow(new IllegalMonitorStateException("Lock expired")).when(lock).unlock();

            assertThatThrownBy(() -> lockService.unlock(lockKey))
                    .isInstanceOf(BaseException.class)
                    .hasFieldOrPropertyWithValue("messageType", MessageType.DISTRIBUTED_LOCK_RELEASE_FAILED);

            verify(lock).unlock();
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "\t"})
        @DisplayName("unlock: Geçersiz lockKey verildiğinde INVALID_LOCK_PARAMETER fırlatmalı")
        void unlock_WhenInvalidLockKey_ShouldThrowInvalidLockParameter(String invalidKey) {
            assertThatThrownBy(() -> lockService.unlock(invalidKey))
                    .isInstanceOf(BaseException.class)
                    .hasFieldOrPropertyWithValue("messageType", MessageType.INVALID_LOCK_PARAMETER);
        }
    }

    @Nested
    @DisplayName("executeWithLock Metot Testleri")
    class ExecuteWithLockTests {

        @Test
        @DisplayName("executeWithLock (Supplier): Kilit alınıp görev başarıyla çalıştırılmalı ve finally'de kilit bırakılmalı")
        void executeWithLock_WhenAcquisitionSucceeds_ShouldExecuteTaskAndUnlockInFinally() throws InterruptedException {
            given(redissonClient.getLock(lockKey)).willReturn(lock);
            given(lock.tryLock(200L, 1000L, TimeUnit.MILLISECONDS)).willReturn(true);
            given(lock.isHeldByCurrentThread()).willReturn(true);

            String result = lockService.executeWithLock(lockKey, 200L, 1000L, () -> "TASK_SUCCESS");

            assertThat(result).isEqualTo("TASK_SUCCESS");
            verify(lock).unlock();
        }

        @Test
        @DisplayName("executeWithLock (Supplier): Kilit süresinde alınamazsa DISTRIBUTED_LOCK_ACQUISITION_FAILED fırlatmalı")
        void executeWithLock_WhenAcquisitionFails_ShouldThrowDistributedLockAcquisitionFailed() throws InterruptedException {
            given(redissonClient.getLock(lockKey)).willReturn(lock);
            given(lock.tryLock(200L, 1000L, TimeUnit.MILLISECONDS)).willReturn(false);

            AtomicBoolean taskExecuted = new AtomicBoolean(false);

            assertThatThrownBy(() -> lockService.executeWithLock(lockKey, 200L, 1000L, () -> {
                taskExecuted.set(true);
                return "SHOULD_NOT_EXECUTE";
            }))
                    .isInstanceOf(BaseException.class)
                    .hasFieldOrPropertyWithValue("messageType", MessageType.DISTRIBUTED_LOCK_ACQUISITION_FAILED);

            assertThat(taskExecuted.get()).isFalse();
            verify(lock, never()).unlock();
        }

        @Test
        @DisplayName("executeWithLock (Supplier): Görev iş mantığı hatası fırlatsa dahi kilit finally bloğunda bırakılmalı")
        void executeWithLock_WhenTaskThrowsException_ShouldStillReleaseLockInFinally() throws InterruptedException {
            given(redissonClient.getLock(lockKey)).willReturn(lock);
            given(lock.tryLock(200L, 1000L, TimeUnit.MILLISECONDS)).willReturn(true);
            given(lock.isHeldByCurrentThread()).willReturn(true);

            assertThatThrownBy(() -> lockService.executeWithLock(lockKey, 200L, 1000L, () -> {
                throw new IllegalStateException("Business logic failed");
            }))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Business logic failed");

            verify(lock).unlock();
        }

        @Test
        @DisplayName("executeWithLock (Supplier): Thread kesintiye uğrarsa DISTRIBUTED_LOCK_INTERRUPTED fırlatmalı")
        void executeWithLock_WhenInterrupted_ShouldThrowDistributedLockInterrupted() throws InterruptedException {
            given(redissonClient.getLock(lockKey)).willReturn(lock);
            given(lock.tryLock(200L, 1000L, TimeUnit.MILLISECONDS)).willThrow(new InterruptedException("Interrupted"));

            assertThatThrownBy(() -> lockService.executeWithLock(lockKey, 200L, 1000L, () -> "FAIL"))
                    .isInstanceOf(BaseException.class)
                    .hasFieldOrPropertyWithValue("messageType", MessageType.DISTRIBUTED_LOCK_INTERRUPTED);

            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            Thread.interrupted(); // cleanup
        }

        @Test
        @DisplayName("executeWithLock: Task null ise INVALID_LOCK_PARAMETER fırlatmalı")
        void executeWithLock_WhenTaskIsNull_ShouldThrowInvalidLockParameter() {
            java.util.function.Supplier<String> nullSupplier = null;
            assertThatThrownBy(() -> lockService.executeWithLock(lockKey, 100L, 500L, nullSupplier))
                    .isInstanceOf(BaseException.class)
                    .hasFieldOrPropertyWithValue("messageType", MessageType.INVALID_LOCK_PARAMETER);

            Runnable nullRunnable = null;
            assertThatThrownBy(() -> lockService.executeWithLock(lockKey, 100L, 500L, nullRunnable))
                    .isInstanceOf(BaseException.class)
                    .hasFieldOrPropertyWithValue("messageType", MessageType.INVALID_LOCK_PARAMETER);
        }

        @Test
        @DisplayName("executeWithLock (Runnable): Void görev başarıyla yürütülmeli ve kilit serbest bırakılmalı")
        void executeWithLock_Runnable_ShouldExecuteSuccessfully() throws InterruptedException {
            given(redissonClient.getLock(lockKey)).willReturn(lock);
            given(lock.tryLock(100L, 500L, TimeUnit.MILLISECONDS)).willReturn(true);
            given(lock.isHeldByCurrentThread()).willReturn(true);

            AtomicBoolean executed = new AtomicBoolean(false);
            lockService.executeWithLock(lockKey, 100L, 500L, () -> executed.set(true));

            assertThat(executed.get()).isTrue();
            verify(lock).unlock();
        }
    }
}
