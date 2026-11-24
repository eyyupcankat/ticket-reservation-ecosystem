package com.eyyupcankat.ticketreservation.seat.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.lock.DistributedLockService;
import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.mapper.SeatMapper;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * SeatLockService'in iki kademeli kilit ve Redisson entegrasyonlu production implementasyonu.
 *
 * <p><b>Mimarideki Rolü ve Prensipleri:</b>
 * <ul>
 *   <li><b>İki Kademeli Kilit (Two-Tier Lock):</b>
 *       Anlık yarış durumlarına (Race Condition) karşı {@link DistributedLockService} ile 2-3 saniyelik
 *       kısa süreli mutex ({@code lock:seat:{seatId}}) alınır. Kritik bölge içinde PostgreSQL transaction'ı
 *       ve Redis 10 dakikalık iş rezervasyon anahtarı ({@code hold:seat:{seatId}}) kaydedilir.</li>
 *   <li><b>Tembel Süre Aşımı (Lazy Expiration Check):</b>
 *       Arka plan poller'ı beklenmeden, kilit süresi dolmuş bir koltuk anında tespit edilip boşa çıkarılır.</li>
 *   <li><b>Tek Sorumluluk İlkesi (SRP):</b>
 *       Koltuk okuma ve arama operasyonları {@link SeatServiceImpl} üzerinde kalırken, tüm kilit ve rezervasyon
 *       mantığı bu serviste izole edilmiştir.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SeatLockServiceImpl implements SeatLockService {

    private static final String LOCK_PREFIX = "lock:seat:";
    private static final String HOLD_PREFIX = "hold:seat:";
    private static final Duration HOLD_DURATION = Duration.ofMinutes(10);
    private static final long MUTEX_WAIT_TIME_MS = 3000;
    private static final long MUTEX_LEASE_TIME_MS = 5000;

    private final SeatLockTransactionDelegate transactionDelegate;
    private final DistributedLockService distributedLockService;
    private final RedissonClient redissonClient;
    private final SeatRepository seatRepository;
    private final SeatMapper seatMapper;

    /**
     * Belirtilen koltuğu kullanıcı adına 10 dakikalığına geçici kilitler.
     *
     * @param seatId kilitlenecek koltuk ID'si
     * @param userId kilitleyen kullanıcı ID'si
     * @return güncellenmiş koltuk bilgisi
     */
    @Override
    public SeatResponseDto lockSeat(UUID seatId, UUID userId) {
        if (seatId == null) {
            throw new BaseException(MessageType.INVALID_LOCK_PARAMETER, "Seat ID cannot be null");
        }
        if (userId == null) {
            throw new BaseException(MessageType.INVALID_LOCK_PARAMETER, "User ID cannot be null");
        }

        String mutexKey = LOCK_PREFIX + seatId;

        Seat lockedSeat = distributedLockService.executeWithLock(
                mutexKey,
                MUTEX_WAIT_TIME_MS,
                MUTEX_LEASE_TIME_MS,
                () -> {
                    // 1. Veritabanı Transaction'ı (REQUIRES_NEW): Koltuk kilitlenir ve commit edilir.
                    Seat seat = transactionDelegate.lockSeatInTransaction(seatId, userId, HOLD_DURATION);

                    // 2. Redis Hold Key: 10 dakikalık TTL ile yazılır (In-Memory hızlı doğrulama için).
                    RBucket<String> holdBucket = redissonClient.getBucket(HOLD_PREFIX + seatId);
                    holdBucket.set(userId.toString(), HOLD_DURATION);

                    return seat;
                }
        );

        return seatMapper.toResponseDto(lockedSeat);
    }

    /**
     * Kullanıcı veya ADMIN tarafından koltuk üzerindeki geçici kilidi kaldırır.
     *
     * @param seatId  kilidi açılacak koltuk ID'si
     * @param userId  talep eden kullanıcı ID'si
     * @param isAdmin kullanıcının ADMIN olup olmadığı
     * @return kilidi açılmış koltuk bilgisi
     */
    @Override
    public SeatResponseDto unlockSeat(UUID seatId, UUID userId, boolean isAdmin) {
        if (seatId == null) {
            throw new BaseException(MessageType.INVALID_LOCK_PARAMETER, "Seat ID cannot be null");
        }
        if (userId == null) {
            throw new BaseException(MessageType.INVALID_LOCK_PARAMETER, "User ID cannot be null");
        }

        String mutexKey = LOCK_PREFIX + seatId;

        Seat unlockedSeat = distributedLockService.executeWithLock(
                mutexKey,
                MUTEX_WAIT_TIME_MS,
                MUTEX_LEASE_TIME_MS,
                () -> {
                    // 1. Veritabanı Transaction'ı (REQUIRES_NEW): Koltuk AVAILABLE durumuna döndürülür ve commit edilir.
                    Seat seat = transactionDelegate.unlockSeatInTransaction(seatId, userId, isAdmin);

                    // 2. Redis Hold Key: Silinir.
                    RBucket<String> holdBucket = redissonClient.getBucket(HOLD_PREFIX + seatId);
                    holdBucket.delete();

                    return seat;
                }
        );

        return seatMapper.toResponseDto(unlockedSeat);
    }

    /**
     * Zaman aşımına uğramış geçici kilitleri toplu olarak sorgulayıp AVAILABLE durumuna geri döndürür.
     *
     * @return serbest bırakılan koltuk sayısı
     */
    @Override
    public int releaseExpiredLocks() {
        List<Seat> expiredSeats = seatRepository.findByStatusAndLockExpiresAtBefore(
                SeatStatus.LOCKED,
                Instant.now()
        );

        if (expiredSeats.isEmpty()) {
            return 0;
        }

        int releasedCount = 0;
        for (Seat expiredSeat : expiredSeats) {
            UUID seatId = expiredSeat.getId();
            String mutexKey = LOCK_PREFIX + seatId;

            try {
                boolean released = distributedLockService.executeWithLock(
                        mutexKey,
                        MUTEX_WAIT_TIME_MS,
                        MUTEX_LEASE_TIME_MS,
                        () -> {
                            boolean isReleased = transactionDelegate.releaseSingleExpiredLockInTransaction(seatId);
                            if (isReleased) {
                                RBucket<String> holdBucket = redissonClient.getBucket(HOLD_PREFIX + seatId);
                                holdBucket.delete();
                            }
                            return isReleased;
                        }
                );

                if (released) {
                    releasedCount++;
                }
            } catch (Exception ex) {
                log.error("Failed to release expired lock for seat id=[{}]", seatId, ex);
            }
        }

        if (releasedCount > 0) {
            log.info("SeatLockExpirationScheduler: Successfully released [{}] expired seat locks", releasedCount);
        }

        return releasedCount;
    }
}
