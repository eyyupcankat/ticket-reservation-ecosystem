package com.eyyupcankat.ticketreservation.seat.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.lock.DistributedLockService;
import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.mapper.SeatMapper;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("SeatLockService & SeatLockTransactionDelegate Unit Tests")
class SeatLockServiceTest {

    @Mock
    private SeatRepository seatRepository;

    @Mock
    private DistributedLockService distributedLockService;

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RBucket<String> rBucket;

    @Mock
    private SeatMapper seatMapper;

    private SeatLockTransactionDelegate transactionDelegate;
    private SeatLockService seatLockService;

    private UUID seatId;
    private UUID userId;
    private UUID otherUserId;
    private Seat seat;

    @BeforeEach
    void setUp() {
        transactionDelegate = new SeatLockTransactionDelegate(seatRepository);
        seatLockService = new SeatLockServiceImpl(
                transactionDelegate,
                distributedLockService,
                redissonClient,
                seatRepository,
                seatMapper
        );

        seatId = UUID.randomUUID();
        userId = UUID.randomUUID();
        otherUserId = UUID.randomUUID();

        seat = Seat.builder()
                .eventId(UUID.randomUUID())
                .seatCode("B-15")
                .price(BigDecimal.valueOf(300))
                .status(SeatStatus.AVAILABLE)
                .version(0L)
                .build();
        seat.setId(seatId);
        seat.initSeatState();
    }

    @Nested
    @DisplayName("Lock Seat Tests (Hold Lock)")
    class LockSeatTests {

        @Test
        @DisplayName("GIVEN Available seat WHEN lockSeat called THEN acquires mutex, locks seat for 10 mins and sets Redis hold key")
        void lockSeat_WhenSeatIsAvailable_ShouldLockSuccessfully() {
            // Mock DistributedLockService to execute task directly
            given(distributedLockService.executeWithLock(eq("lock:seat:" + seatId), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(invocation -> {
                        Supplier<Seat> supplier = invocation.getArgument(3);
                        return supplier.get();
                    });

            given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));
            given(seatRepository.save(any(Seat.class))).willAnswer(inv -> inv.getArgument(0));
            given(redissonClient.<String>getBucket("hold:seat:" + seatId)).willReturn(rBucket);

            SeatResponseDto expectedDto = SeatResponseDto.builder()
                    .id(seatId)
                    .seatCode("B-15")
                    .status(SeatStatus.LOCKED)
                    .lockedBy(userId)
                    .build();
            given(seatMapper.toResponseDto(any(Seat.class))).willReturn(expectedDto);

            SeatResponseDto result = seatLockService.lockSeat(seatId, userId);

            assertThat(result).isNotNull();
            assertThat(result.getStatus()).isEqualTo(SeatStatus.LOCKED);
            assertThat(result.getLockedBy()).isEqualTo(userId);

            verify(rBucket).set(eq(userId.toString()), eq(Duration.ofMinutes(10)));
            verify(seatRepository).save(any(Seat.class));
        }

        @Test
        @DisplayName("GIVEN Locked seat with expired TTL (Lazy Expiration) WHEN lockSeat called THEN resets to AVAILABLE and locks for new user")
        void lockSeat_WhenSeatIsLockedButExpired_ShouldTriggerLazyExpirationAndLockForNewUser() {
            // Koltuk geçmişte kilitlenmiş ve süresi dolmuş (Lazy Expiration senaryosu)
            seat.setStatus(SeatStatus.LOCKED);
            seat.setLockedBy(otherUserId);
            seat.setLockExpiresAt(Instant.now().minusSeconds(30)); // 30 saniye önce süresi dolmuş
            seat.initSeatState();

            given(distributedLockService.executeWithLock(eq("lock:seat:" + seatId), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(invocation -> {
                        Supplier<Seat> supplier = invocation.getArgument(3);
                        return supplier.get();
                    });

            given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));
            given(seatRepository.save(any(Seat.class))).willAnswer(inv -> inv.getArgument(0));
            given(redissonClient.<String>getBucket("hold:seat:" + seatId)).willReturn(rBucket);

            SeatResponseDto expectedDto = SeatResponseDto.builder()
                    .id(seatId)
                    .status(SeatStatus.LOCKED)
                    .lockedBy(userId)
                    .build();
            given(seatMapper.toResponseDto(any(Seat.class))).willReturn(expectedDto);

            SeatResponseDto result = seatLockService.lockSeat(seatId, userId);

            assertThat(result).isNotNull();
            assertThat(result.getLockedBy()).isEqualTo(userId);
            verify(rBucket).set(eq(userId.toString()), eq(Duration.ofMinutes(10)));
        }

        @Test
        @DisplayName("GIVEN Locked seat by same user WHEN lockSeat called THEN refreshes TTL for 10 minutes")
        void lockSeat_WhenSeatIsAlreadyLockedBySameUser_ShouldRefreshLockTtl() {
            seat.setStatus(SeatStatus.LOCKED);
            seat.setLockedBy(userId);
            seat.setLockExpiresAt(Instant.now().plusSeconds(300));
            seat.initSeatState();

            given(distributedLockService.executeWithLock(eq("lock:seat:" + seatId), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(invocation -> {
                        Supplier<Seat> supplier = invocation.getArgument(3);
                        return supplier.get();
                    });

            given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));
            given(seatRepository.save(any(Seat.class))).willAnswer(inv -> inv.getArgument(0));
            given(redissonClient.<String>getBucket("hold:seat:" + seatId)).willReturn(rBucket);
            given(rBucket.get()).willReturn(userId.toString());

            SeatResponseDto expectedDto = SeatResponseDto.builder()
                    .id(seatId)
                    .status(SeatStatus.LOCKED)
                    .lockedBy(userId)
                    .build();
            given(seatMapper.toResponseDto(any(Seat.class))).willReturn(expectedDto);

            SeatResponseDto result = seatLockService.lockSeat(seatId, userId);

            assertThat(result).isNotNull();
            verify(seatRepository).save(any(Seat.class));
            verify(rBucket).set(eq(userId.toString()), eq(Duration.ofMinutes(10)));
        }

        @Test
        @DisplayName("GIVEN Redis hold key belongs to another user WHEN lockSeat called THEN fast-fails with 409 without acquiring mutex or hitting DB")
        @SuppressWarnings("unchecked")
        void lockSeat_WhenHoldKeyBelongsToAnotherUser_ShouldFastFailWithoutMutexOrDb() {
            given(redissonClient.<String>getBucket("hold:seat:" + seatId)).willReturn(rBucket);
            given(rBucket.get()).willReturn(otherUserId.toString());

            assertThatThrownBy(() -> seatLockService.lockSeat(seatId, userId))
                    .isInstanceOf(BaseException.class)
                    .extracting(e -> ((BaseException) e).getMessageType())
                    .isEqualTo(MessageType.SEAT_ALREADY_LOCKED_BY_OTHER);

            verify(distributedLockService, never()).executeWithLock(anyString(), anyLong(), anyLong(), any(Supplier.class));
            verify(seatRepository, never()).findById(any());
            verify(seatRepository, never()).save(any(Seat.class));
        }

        @Test
        @DisplayName("GIVEN Locked seat by another user WHEN lockSeat called THEN throws SEAT_ALREADY_LOCKED_BY_OTHER (409)")
        void lockSeat_WhenSeatLockedByAnotherUser_ShouldThrowConflict() {
            seat.setStatus(SeatStatus.LOCKED);
            seat.setLockedBy(otherUserId);
            seat.setLockExpiresAt(Instant.now().plusSeconds(300));
            seat.initSeatState();

            given(redissonClient.<String>getBucket("hold:seat:" + seatId)).willReturn(rBucket);
            given(distributedLockService.executeWithLock(eq("lock:seat:" + seatId), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(invocation -> {
                        Supplier<Seat> supplier = invocation.getArgument(3);
                        return supplier.get();
                    });

            given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));

            assertThatThrownBy(() -> seatLockService.lockSeat(seatId, userId))
                    .isInstanceOf(BaseException.class)
                    .extracting(e -> ((BaseException) e).getMessageType())
                    .isEqualTo(MessageType.SEAT_ALREADY_LOCKED_BY_OTHER);

            verify(seatRepository, never()).save(any(Seat.class));
        }

        @Test
        @DisplayName("GIVEN Sold seat WHEN lockSeat called THEN throws SEAT_ALREADY_RESERVED (409)")
        void lockSeat_WhenSeatIsSold_ShouldThrowConflict() {
            seat.setStatus(SeatStatus.SOLD);
            seat.initSeatState();

            given(redissonClient.<String>getBucket("hold:seat:" + seatId)).willReturn(rBucket);
            given(distributedLockService.executeWithLock(eq("lock:seat:" + seatId), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(invocation -> {
                        Supplier<Seat> supplier = invocation.getArgument(3);
                        return supplier.get();
                    });

            given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));

            assertThatThrownBy(() -> seatLockService.lockSeat(seatId, userId))
                    .isInstanceOf(BaseException.class)
                    .extracting(e -> ((BaseException) e).getMessageType())
                    .isEqualTo(MessageType.SEAT_ALREADY_RESERVED);
        }

        @Test
        @DisplayName("GIVEN Blocked seat WHEN lockSeat called THEN throws SEAT_NOT_ELIGIBLE_FOR_LOCK (400)")
        void lockSeat_WhenSeatIsBlocked_ShouldThrowBadRequest() {
            seat.setStatus(SeatStatus.BLOCKED);
            seat.initSeatState();

            given(redissonClient.<String>getBucket("hold:seat:" + seatId)).willReturn(rBucket);
            given(distributedLockService.executeWithLock(eq("lock:seat:" + seatId), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(invocation -> {
                        Supplier<Seat> supplier = invocation.getArgument(3);
                        return supplier.get();
                    });

            given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));

            assertThatThrownBy(() -> seatLockService.lockSeat(seatId, userId))
                    .isInstanceOf(BaseException.class)
                    .extracting(e -> ((BaseException) e).getMessageType())
                    .isEqualTo(MessageType.SEAT_NOT_ELIGIBLE_FOR_LOCK);
        }

        @Test
        @DisplayName("GIVEN Non-existent seat WHEN lockSeat called THEN throws SEAT_NOT_FOUND (404)")
        void lockSeat_WhenSeatNotFound_ShouldThrowNotFound() {
            given(redissonClient.<String>getBucket("hold:seat:" + seatId)).willReturn(rBucket);
            given(distributedLockService.executeWithLock(eq("lock:seat:" + seatId), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(invocation -> {
                        Supplier<Seat> supplier = invocation.getArgument(3);
                        return supplier.get();
                    });

            given(seatRepository.findById(seatId)).willReturn(Optional.empty());

            assertThatThrownBy(() -> seatLockService.lockSeat(seatId, userId))
                    .isInstanceOf(BaseException.class)
                    .extracting(e -> ((BaseException) e).getMessageType())
                    .isEqualTo(MessageType.SEAT_NOT_FOUND);
        }

        @Test
        @DisplayName("GIVEN Null parameter WHEN lockSeat called THEN throws INVALID_LOCK_PARAMETER (400)")
        void lockSeat_WhenParametersAreNull_ShouldThrowBadRequest() {
            assertThatThrownBy(() -> seatLockService.lockSeat(null, userId))
                    .isInstanceOf(BaseException.class)
                    .extracting(e -> ((BaseException) e).getMessageType())
                    .isEqualTo(MessageType.INVALID_LOCK_PARAMETER);

            assertThatThrownBy(() -> seatLockService.lockSeat(seatId, null))
                    .isInstanceOf(BaseException.class)
                    .extracting(e -> ((BaseException) e).getMessageType())
                    .isEqualTo(MessageType.INVALID_LOCK_PARAMETER);
        }
    }

    @Nested
    @DisplayName("Unlock Seat Tests (Manual Unlock)")
    class UnlockSeatTests {

        @Test
        @DisplayName("GIVEN Locked seat WHEN unlocked by owner THEN transitions to AVAILABLE and deletes Redis key")
        void unlockSeat_WhenUnlockedByOwner_ShouldSucceed() {
            seat.setStatus(SeatStatus.LOCKED);
            seat.setLockedBy(userId);
            seat.setLockExpiresAt(Instant.now().plusSeconds(500));
            seat.initSeatState();

            given(distributedLockService.executeWithLock(eq("lock:seat:" + seatId), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(invocation -> {
                        Supplier<Seat> supplier = invocation.getArgument(3);
                        return supplier.get();
                    });

            given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));
            given(seatRepository.save(any(Seat.class))).willAnswer(inv -> inv.getArgument(0));
            given(redissonClient.<String>getBucket("hold:seat:" + seatId)).willReturn(rBucket);

            SeatResponseDto expectedDto = SeatResponseDto.builder()
                    .id(seatId)
                    .status(SeatStatus.AVAILABLE)
                    .build();
            given(seatMapper.toResponseDto(any(Seat.class))).willReturn(expectedDto);

            SeatResponseDto result = seatLockService.unlockSeat(seatId, userId, false);

            assertThat(result).isNotNull();
            assertThat(result.getStatus()).isEqualTo(SeatStatus.AVAILABLE);

            verify(rBucket).delete();
            verify(seatRepository).save(any(Seat.class));
        }

        @Test
        @DisplayName("GIVEN Locked seat WHEN unlocked by ADMIN THEN bypasses ownership and succeeds")
        void unlockSeat_WhenUnlockedByAdmin_ShouldSucceed() {
            seat.setStatus(SeatStatus.LOCKED);
            seat.setLockedBy(otherUserId);
            seat.setLockExpiresAt(Instant.now().plusSeconds(500));
            seat.initSeatState();

            given(distributedLockService.executeWithLock(eq("lock:seat:" + seatId), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(invocation -> {
                        Supplier<Seat> supplier = invocation.getArgument(3);
                        return supplier.get();
                    });

            given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));
            given(seatRepository.save(any(Seat.class))).willAnswer(inv -> inv.getArgument(0));
            given(redissonClient.<String>getBucket("hold:seat:" + seatId)).willReturn(rBucket);

            SeatResponseDto expectedDto = SeatResponseDto.builder()
                    .id(seatId)
                    .status(SeatStatus.AVAILABLE)
                    .build();
            given(seatMapper.toResponseDto(any(Seat.class))).willReturn(expectedDto);

            SeatResponseDto result = seatLockService.unlockSeat(seatId, userId, true);

            assertThat(result).isNotNull();
            assertThat(result.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
            verify(rBucket).delete();
        }

        @Test
        @DisplayName("GIVEN Locked seat WHEN unlocked by unauthorized user THEN throws SEAT_UNLOCK_FORBIDDEN (403)")
        void unlockSeat_WhenUnlockedByUnauthorizedUser_ShouldThrowForbidden() {
            seat.setStatus(SeatStatus.LOCKED);
            seat.setLockedBy(otherUserId);
            seat.setLockExpiresAt(Instant.now().plusSeconds(500));
            seat.initSeatState();

            given(distributedLockService.executeWithLock(eq("lock:seat:" + seatId), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(invocation -> {
                        Supplier<Seat> supplier = invocation.getArgument(3);
                        return supplier.get();
                    });

            given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));

            assertThatThrownBy(() -> seatLockService.unlockSeat(seatId, userId, false))
                    .isInstanceOf(BaseException.class)
                    .extracting(e -> ((BaseException) e).getMessageType())
                    .isEqualTo(MessageType.SEAT_UNLOCK_FORBIDDEN);

            verify(seatRepository, never()).save(any(Seat.class));
            verify(rBucket, never()).delete();
        }

        @Test
        @DisplayName("GIVEN Available seat WHEN unlockSeat called THEN throws SEAT_NOT_ELIGIBLE_FOR_LOCK (400)")
        void unlockSeat_WhenSeatIsNotLocked_ShouldThrowBadRequest() {
            given(distributedLockService.executeWithLock(eq("lock:seat:" + seatId), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(invocation -> {
                        Supplier<Seat> supplier = invocation.getArgument(3);
                        return supplier.get();
                    });

            given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));

            assertThatThrownBy(() -> seatLockService.unlockSeat(seatId, userId, false))
                    .isInstanceOf(BaseException.class)
                    .extracting(e -> ((BaseException) e).getMessageType())
                    .isEqualTo(MessageType.SEAT_NOT_ELIGIBLE_FOR_LOCK);
        }
    }

    @Nested
    @DisplayName("Evict Hold Key Tests (Centralized Redis Cleanup)")
    class EvictHoldKeyTests {

        @Test
        @DisplayName("GIVEN Valid seatId WHEN evictHoldKey called THEN deletes Redis hold bucket")
        void evictHoldKey_WhenSeatIdValid_ShouldDeleteBucket() {
            given(redissonClient.<String>getBucket("hold:seat:" + seatId)).willReturn(rBucket);

            seatLockService.evictHoldKey(seatId);

            verify(redissonClient).getBucket("hold:seat:" + seatId);
            verify(rBucket).delete();
        }

        @Test
        @DisplayName("GIVEN Null seatId WHEN evictHoldKey called THEN throws INVALID_LOCK_PARAMETER")
        void evictHoldKey_WhenSeatIdNull_ShouldThrowInvalidLockParameter() {
            assertThatThrownBy(() -> seatLockService.evictHoldKey(null))
                    .isInstanceOf(BaseException.class)
                    .extracting(e -> ((BaseException) e).getMessageType())
                    .isEqualTo(MessageType.INVALID_LOCK_PARAMETER);

            verify(redissonClient, never()).getBucket(anyString());
        }

        @Test
        @DisplayName("GIVEN Redis outage WHEN evictHoldKey called THEN propagates RedisException (Fail-Closed)")
        void evictHoldKey_WhenRedisFails_ShouldPropagateRedisException() {
            given(redissonClient.<String>getBucket("hold:seat:" + seatId)).willReturn(rBucket);
            given(rBucket.delete()).willThrow(new RedisException("Redis connection refused"));

            assertThatThrownBy(() -> seatLockService.evictHoldKey(seatId))
                    .isInstanceOf(RedisException.class)
                    .hasMessageContaining("Redis connection refused");
        }
    }

    @Nested
    @DisplayName("Extend Hold Key Tests (Payment Grace Window Redis TTL Sync)")
    class ExtendHoldKeyTests {

        @Test
        @DisplayName("GIVEN Valid seatId, userId and positive ttlSeconds WHEN extendHoldKey called THEN updates hold bucket with new Duration")
        void extendHoldKey_WhenParamsValid_ShouldUpdateHoldBucketTtl() {
            given(redissonClient.<String>getBucket("hold:seat:" + seatId)).willReturn(rBucket);

            seatLockService.extendHoldKey(seatId, userId, 120L);

            verify(redissonClient).getBucket("hold:seat:" + seatId);
            verify(rBucket).set(eq(userId.toString()), eq(Duration.ofSeconds(120L)));
        }

        @Test
        @DisplayName("GIVEN Null seatId, null userId, or non-positive ttlSeconds WHEN extendHoldKey called THEN throws INVALID_LOCK_PARAMETER")
        void extendHoldKey_WhenParamsInvalid_ShouldThrowInvalidLockParameter() {
            assertThatThrownBy(() -> seatLockService.extendHoldKey(null, userId, 120L))
                    .isInstanceOf(BaseException.class)
                    .extracting(e -> ((BaseException) e).getMessageType())
                    .isEqualTo(MessageType.INVALID_LOCK_PARAMETER);

            assertThatThrownBy(() -> seatLockService.extendHoldKey(seatId, null, 120L))
                    .isInstanceOf(BaseException.class)
                    .extracting(e -> ((BaseException) e).getMessageType())
                    .isEqualTo(MessageType.INVALID_LOCK_PARAMETER);

            assertThatThrownBy(() -> seatLockService.extendHoldKey(seatId, userId, 0L))
                    .isInstanceOf(BaseException.class)
                    .extracting(e -> ((BaseException) e).getMessageType())
                    .isEqualTo(MessageType.INVALID_LOCK_PARAMETER);

            assertThatThrownBy(() -> seatLockService.extendHoldKey(seatId, userId, -10L))
                    .isInstanceOf(BaseException.class)
                    .extracting(e -> ((BaseException) e).getMessageType())
                    .isEqualTo(MessageType.INVALID_LOCK_PARAMETER);

            verify(redissonClient, never()).getBucket(anyString());
        }

        @Test
        @DisplayName("GIVEN Redis outage WHEN extendHoldKey called THEN propagates RedisException (Fail-Closed)")
        void extendHoldKey_WhenRedisFails_ShouldPropagateRedisException() {
            given(redissonClient.<String>getBucket("hold:seat:" + seatId)).willReturn(rBucket);
            org.mockito.Mockito.doThrow(new RedisException("Redis write timeout"))
                    .when(rBucket).set(eq(userId.toString()), eq(Duration.ofSeconds(120L)));

            assertThatThrownBy(() -> seatLockService.extendHoldKey(seatId, userId, 120L))
                    .isInstanceOf(RedisException.class)
                    .hasMessageContaining("Redis write timeout");
        }
    }

    @Nested
    @DisplayName("Release Expired Locks Tests (Scheduler Pageable Batching)")
    class ReleaseExpiredLocksTests {

        @Test
        @DisplayName("GIVEN Expired locked seats WHEN releaseExpiredLocks called THEN unlocks seats via Pageable batch and deletes Redis keys")
        void releaseExpiredLocks_WhenExpiredSeatsExist_ShouldReleaseAll() {
            seat.setStatus(SeatStatus.LOCKED);
            seat.setLockedBy(userId);
            seat.setLockExpiresAt(Instant.now().minusSeconds(10));
            seat.initSeatState();

            given(seatRepository.findByStatusAndLockExpiresAtBefore(
                    eq(SeatStatus.LOCKED), any(Instant.class), eq(PageRequest.of(0, 500))))
                    .willReturn(List.of(seat));

            given(distributedLockService.executeWithLock(eq("lock:seat:" + seatId), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(invocation -> {
                        Supplier<Boolean> supplier = invocation.getArgument(3);
                        return supplier.get();
                    });

            given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));
            given(seatRepository.save(any(Seat.class))).willAnswer(inv -> inv.getArgument(0));
            given(redissonClient.<String>getBucket("hold:seat:" + seatId)).willReturn(rBucket);

            int releasedCount = seatLockService.releaseExpiredLocks();

            assertThat(releasedCount).isEqualTo(1);
            assertThat(seat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
            assertThat(seat.getLockedBy()).isNull();
            assertThat(seat.getLockExpiresAt()).isNull();

            verify(rBucket).delete();
            verify(seatRepository, times(1)).findByStatusAndLockExpiresAtBefore(
                    eq(SeatStatus.LOCKED), any(Instant.class), eq(PageRequest.of(0, 500)));
        }

        @Test
        @DisplayName("GIVEN No expired seats WHEN releaseExpiredLocks called THEN returns 0")
        void releaseExpiredLocks_WhenNoExpiredSeats_ShouldReturnZero() {
            given(seatRepository.findByStatusAndLockExpiresAtBefore(
                    eq(SeatStatus.LOCKED), any(Instant.class), eq(PageRequest.of(0, 500))))
                    .willReturn(List.of());

            int releasedCount = seatLockService.releaseExpiredLocks();

            assertThat(releasedCount).isEqualTo(0);
            verify(distributedLockService, never()).executeWithLock(anyString(), anyLong(), anyLong(), any(Supplier.class));
        }

        @Test
        @DisplayName("GIVEN Full first batch (500) and partial second batch (1) WHEN releaseExpiredLocks called THEN processes multiple batches and stops on partial batch")
        @SuppressWarnings("unchecked")
        void releaseExpiredLocks_WhenMultipleBatchesExist_ShouldLoopUntilPartialBatch() {
            List<Seat> firstBatch = new ArrayList<>(500);
            for (int i = 0; i < 500; i++) {
                Seat s = Seat.builder().status(SeatStatus.LOCKED).build();
                s.setId(UUID.randomUUID());
                firstBatch.add(s);
            }
            Seat secondBatchSeat = Seat.builder().status(SeatStatus.LOCKED).build();
            secondBatchSeat.setId(UUID.randomUUID());

            given(seatRepository.findByStatusAndLockExpiresAtBefore(
                    eq(SeatStatus.LOCKED), any(Instant.class), eq(PageRequest.of(0, 500))))
                    .willReturn(firstBatch, List.of(secondBatchSeat));

            given(distributedLockService.executeWithLock(anyString(), anyLong(), anyLong(), any(Supplier.class)))
                    .willReturn(true);

            int releasedCount = seatLockService.releaseExpiredLocks();

            assertThat(releasedCount).isEqualTo(501);
            verify(seatRepository, times(2)).findByStatusAndLockExpiresAtBefore(
                    eq(SeatStatus.LOCKED), any(Instant.class), eq(PageRequest.of(0, 500)));
        }

        @Test
        @DisplayName("GIVEN Full batch where 0 seats can be released WHEN releaseExpiredLocks called THEN breaks loop immediately to avoid infinite loop")
        @SuppressWarnings("unchecked")
        void releaseExpiredLocks_WhenBatchReleasesZeroSeats_ShouldBreakImmediately() {
            List<Seat> fullBatch = new ArrayList<>(500);
            for (int i = 0; i < 500; i++) {
                Seat s = Seat.builder().status(SeatStatus.LOCKED).build();
                s.setId(UUID.randomUUID());
                fullBatch.add(s);
            }

            given(seatRepository.findByStatusAndLockExpiresAtBefore(
                    eq(SeatStatus.LOCKED), any(Instant.class), eq(PageRequest.of(0, 500))))
                    .willReturn(fullBatch);

            given(distributedLockService.executeWithLock(anyString(), anyLong(), anyLong(), any(Supplier.class)))
                    .willReturn(false);

            int releasedCount = seatLockService.releaseExpiredLocks();

            assertThat(releasedCount).isEqualTo(0);
            verify(seatRepository, times(1)).findByStatusAndLockExpiresAtBefore(
                    eq(SeatStatus.LOCKED), any(Instant.class), eq(PageRequest.of(0, 500)));
        }
    }
}
