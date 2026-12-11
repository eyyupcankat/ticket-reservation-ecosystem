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
import org.springframework.data.domain.PageRequest;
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

    // Zaman ve sayfa sınırlı batch parametreleri:
    // 50s scheduler lider kilidi süresi içinde güvenle tamamlanması için max 5 batch ve 40s üst sınırı uygulanır.
    private static final int EXPIRED_LOCK_BATCH_SIZE = 500;
    private static final int MAX_BATCHES_PER_RUN = 5;
    private static final long MAX_EXECUTION_DURATION_MS = 40_000L;

    private final SeatLockTransactionDelegate transactionDelegate;
    private final DistributedLockService distributedLockService;
    private final RedissonClient redissonClient;
    private final SeatRepository seatRepository;
    private final SeatMapper seatMapper;

    /**
     * Belirtilen koltuğu kullanıcı adına 10 dakikalığına geçici kilitler.
     *
     * <p><b>O(1) Fast-Fail Stratejisi:</b>
     * Dağıtık mutex ({@code lock:seat:{seatId}}) veya veritabanı bağlantısı tüketilmeden önce
     * Redis {@code hold:seat:{seatId}} anahtarı okunur. Başka bir kullanıcı aktif kilide sahipse
     * istek anında {@code 409 Conflict} ile reddedilir. Anahtar yoksa veya aynı kullanıcıya aitse
     * gerçek durum doğrulaması (Lazy Expiration dahil) veritabanı (Source of Truth) üzerinden yapılır.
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

        // O(1) Fast-Fail: Koltuk Redis'te başka bir kullanıcıya ait aktif bir hold anahtarına sahipse
        // dağıtık mutex ve PostgreSQL bağlantı havuzunu meşgul etmeden anında 409 Conflict fırlat.
        // Anahtar null ise veya aynı kullanıcıya aitse akış mutex + DB'ye devam eder (DB = Source of Truth).
        RBucket<String> fastFailBucket = redissonClient.getBucket(HOLD_PREFIX + seatId);
        String currentHolder = fastFailBucket.get();
        if (currentHolder != null && !currentHolder.equals(userId.toString())) {
            log.debug("Fast-Fail: Seat [{}] is currently held in Redis by user [{}], rejecting user [{}]",
                    seatId, currentHolder, userId);
            throw new BaseException(MessageType.SEAT_ALREADY_LOCKED_BY_OTHER, seatId.toString());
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

                    // 2. Redis Hold Key: Merkezi silme metodu ile temizlenir.
                    evictHoldKey(seatId);

                    return seat;
                }
        );

        return seatMapper.toResponseDto(unlockedSeat);
    }

    /**
     * Belirtilen koltuğa ait Redis geçici kilit anahtarını ({@code hold:seat:{seatId}}) siler.
     *
     * <p><b>Fail-Closed Tasarımı:</b>
     * {@code RedisException} kasıtlı olarak yutulmaz; doğrudan çağıran katmana iletilir.
     * Böylece {@code @Transactional} servisler (örn. idari blokaj veya bilet iptali) Redis
     * kesintisi sırasında veritabanı değişikliğini geri alarak DB/Redis split-brain durumunu engeller.
     *
     * @param seatId Redis hold anahtarı silinecek koltuğun UUID'si
     */
    @Override
    public void evictHoldKey(UUID seatId) {
        if (seatId == null) {
            throw new BaseException(MessageType.INVALID_LOCK_PARAMETER, "Seat ID cannot be null");
        }

        // Fail-Closed: RedisException yakalanmaz; transactional çağıranların rollback yapması garanti edilir.
        RBucket<String> holdBucket = redissonClient.getBucket(HOLD_PREFIX + seatId);
        holdBucket.delete();
        log.debug("Evicted Redis hold key for seat id=[{}]", seatId);
    }

    /**
     * Belirtilen koltuğa ait Redis geçici kilit anahtarını ({@code hold:seat:{seatId}})
     * verilen kullanıcı ve yeni TTL süresiyle atomik olarak yeniler.
     *
     * <p><b>İş Akışı ve Fail-Closed Tasarımı:</b>
     * <ol>
     *   <li>{@code seatId}, {@code userId} null ise veya {@code ttlSeconds <= 0} ise
     *       {@link MessageType#INVALID_LOCK_PARAMETER} istisnası fırlatılır.</li>
     *   <li>{@code hold:seat:{seatId}} bucket'ına {@code userId.toString()} değeri
     *       {@code Duration.ofSeconds(ttlSeconds)} süresiyle yazılır.</li>
     *   <li>{@code RedisException} kasıtlı olarak yutulmaz; çağıran Saga/Transaction katmanı
     *       DB ile Redis arasında kilit süresi sapması (split-brain) oluşmadan işlemi güvenli biçimde keser.</li>
     * </ol>
     *
     * @param seatId     Redis hold anahtarı uzatılacak koltuğun UUID'si
     * @param userId     kilidin sahibi olan kullanıcının UUID'si
     * @param ttlSeconds yeni TTL süresi (saniye, {@code > 0})
     */
    @Override
    public void extendHoldKey(UUID seatId, UUID userId, long ttlSeconds) {
        if (seatId == null) {
            throw new BaseException(MessageType.INVALID_LOCK_PARAMETER, "Seat ID cannot be null");
        }
        if (userId == null) {
            throw new BaseException(MessageType.INVALID_LOCK_PARAMETER, "User ID cannot be null");
        }
        if (ttlSeconds <= 0) {
            throw new BaseException(MessageType.INVALID_LOCK_PARAMETER, "TTL seconds must be greater than zero");
        }

        // Fail-Closed: RedisException yakalanmaz; DB kilit uzatması ile Redis TTL senkronizasyonu garanti edilir.
        RBucket<String> holdBucket = redissonClient.getBucket(HOLD_PREFIX + seatId);
        holdBucket.set(userId.toString(), Duration.ofSeconds(ttlSeconds));
        log.debug("Extended Redis hold key for seat id=[{}], user id=[{}], ttlSeconds=[{}]",
                seatId, userId, ttlSeconds);
    }

    /**
     * Zaman aşımına uğramış geçici kilitleri zaman ve sayfa sınırlı batch'ler halinde sorgulayıp
     * AVAILABLE durumuna geri döndürür.
     *
     * <p><b>Neden Pageable Batching ve Süre/Batch Sınırı?</b>
     * <ul>
     *   <li><b>OOM Koruması:</b> Tüm süresi dolmuş kayıtları tek seferde belleğe almak yerine
     *       {@code EXPIRED_LOCK_BATCH_SIZE} (500) kayıtlık paketler çekilir.</li>
     *   <li><b>Scheduler Lease Güvenliği:</b> En fazla {@code MAX_BATCHES_PER_RUN} (5) batch veya
     *       {@code MAX_EXECUTION_DURATION_MS} (40s) çalışarak 50 saniyelik lider kilidi dolmadan
     *       işlemin güvenle sonlanmasını sağlar.</li>
     *   <li><b>Sonsuz Döngü Koruması:</b> Bir batch içinde hiçbir koltuk serbest bırakılamazsa
     *       ({@code batchReleased == 0}) veya dönen kayıt sayısı batch boyutundan küçükse döngü kırılır.</li>
     * </ul>
     *
     * @return toplam serbest bırakılan koltuk sayısı
     */
    @Override
    public int releaseExpiredLocks() {
        long startTimeMs = System.currentTimeMillis();
        int totalReleasedCount = 0;
        int batchCount = 0;

        while (batchCount < MAX_BATCHES_PER_RUN
                && (System.currentTimeMillis() - startTimeMs) < MAX_EXECUTION_DURATION_MS) {
            List<Seat> expiredSeats = seatRepository.findByStatusAndLockExpiresAtBefore(
                    SeatStatus.LOCKED,
                    Instant.now(),
                    PageRequest.of(0, EXPIRED_LOCK_BATCH_SIZE)
            );

            if (expiredSeats.isEmpty()) {
                break;
            }

            int batchReleased = 0;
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
                                    evictHoldKey(seatId);
                                }
                                return isReleased;
                            }
                    );

                    if (released) {
                        batchReleased++;
                    }
                } catch (Exception ex) {
                    log.error("Failed to release expired lock for seat id=[{}]", seatId, ex);
                }
            }

            totalReleasedCount += batchReleased;
            batchCount++;

            // batchReleased == 0: Kalan koltuklar hata/kilit nedeniyle bırakılamıyorsa aynı sayfayı
            // tekrar tekrar çekerek sonsuz döngüye girmeyi önle.
            // expiredSeats.size() < EXPIRED_LOCK_BATCH_SIZE: Başka süresi dolmuş koltuk kalmadı.
            if (batchReleased == 0 || expiredSeats.size() < EXPIRED_LOCK_BATCH_SIZE) {
                break;
            }
        }

        if (totalReleasedCount > 0) {
            log.info("SeatLockExpirationScheduler: Successfully released [{}] expired seat locks across [{}] batch(es)",
                    totalReleasedCount, batchCount);
        }

        return totalReleasedCount;
    }
}
