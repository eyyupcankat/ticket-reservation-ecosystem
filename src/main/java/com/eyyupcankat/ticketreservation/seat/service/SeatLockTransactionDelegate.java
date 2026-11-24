package com.eyyupcankat.ticketreservation.seat.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Koltuk kilit operasyonlarının veritabanı işlemlerini bağımsız ve atomik bir
 * veritabanı transaction'ı içinde (REQUIRES_NEW) yürüten yardımcı delegatör sınıfı.
 *
 * <p><b>Mimari Önemi ve Neden Ayrı Bir Sınıf Olarak Var?</b>
 * <ul>
 *   <li><b>Distributed Lock Before Transaction Trap:</b> Spring {@code @Transactional} metodun dışına
 *       dağıtık kilit konulduğunda, transaction commit olmadan kilit serbest bırakılırsa diğer thread'ler
 *       henüz commit olmamış veriyi okuyabilir (Race Condition).</li>
 *   <li>Bu delegatör sayesinde, dağıtık kilit bloğunun <i>içerisinde</i> yeni bir veritabanı transaction'ı
 *       başlatılır, entity kaydedilip commit edilir ve kilit ancak commit tamamlandıktan sonra serbest bırakılır.</li>
 *   <li>Aynı sınıf içi self-invocation Spring AOP proxy'sini bypass ettiği için bu operasyonlar ayrı bir
 *       {@link Component} olarak tasarlanmıştır.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SeatLockTransactionDelegate {

    private final SeatRepository seatRepository;

    /**
     * Koltuğu veritabanında 10 dakikalığına kilitler. Lazy Expiration kontrolü uygular.
     *
     * @param seatId       kilitlenecek koltuk ID'si
     * @param userId       kilitleyen kullanıcı ID'si
     * @param lockDuration kilit geçerlilik süresi (örn. 10 dakika)
     * @return güncellenmiş ve commit edilmiş {@link Seat} entity'si
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Seat lockSeatInTransaction(UUID seatId, UUID userId, Duration lockDuration) {
        Seat seat = seatRepository.findById(seatId)
                .orElseThrow(() -> new BaseException(MessageType.SEAT_NOT_FOUND, "id", seatId.toString()));

        // 1. Tembel Süre Aşımı Denetimi (Lazy Expiration Check)
        // Eğer koltuk LOCKED görünüyor ama lock_expires_at geçmişte kalmışsa poller beklenmeden kilit düşürülür.
        if (SeatStatus.LOCKED.equals(seat.getStatus()) && seat.isLockExpired()) {
            log.info("Seat [id={}] lock expired at [{}]. Lazy expiration triggered: transitioning to AVAILABLE.",
                    seat.getId(), seat.getLockExpiresAt());
            seat.releaseLock();
        }

        // 2. Durum Kontrolleri
        if (SeatStatus.SOLD.equals(seat.getStatus())) {
            log.warn("Fail-Secure: Cannot lock seat [id={}] because it is already SOLD", seatId);
            throw new BaseException(MessageType.SEAT_ALREADY_RESERVED, seat.getSeatCode());
        }

        if (SeatStatus.BLOCKED.equals(seat.getStatus())) {
            log.warn("Fail-Secure: Cannot lock seat [id={}] because it is BLOCKED by organizer", seatId);
            throw new BaseException(MessageType.SEAT_NOT_ELIGIBLE_FOR_LOCK, seat.getSeatCode(), "BLOCKED");
        }

        if (SeatStatus.LOCKED.equals(seat.getStatus())) {
            // Koltuk halen geçerli bir kilit altında:
            if (seat.getLockedBy() != null && seat.getLockedBy().equals(userId)) {
                // Aynı kullanıcı kilidi yeniliyor (Refresh TTL)
                Instant expiresAt = Instant.now().plus(lockDuration);
                seat.setLockExpiresAt(expiresAt);
                log.info("Seat [id={}] lock TTL refreshed by same user [id={}] until [{}]", seatId, userId, expiresAt);
                return seatRepository.save(seat);
            } else {
                // Başka bir kullanıcı tarafından tutuluyor
                log.warn("Fail-Secure: Seat [id={}] is currently locked by another user [id={}]",
                        seatId, seat.getLockedBy());
                throw new BaseException(MessageType.SEAT_ALREADY_LOCKED_BY_OTHER, seat.getSeatCode());
            }
        }

        if (SeatStatus.AVAILABLE.equals(seat.getStatus())) {
            Instant expiresAt = Instant.now().plus(lockDuration);
            seat.lock(userId, expiresAt);
            Seat savedSeat = seatRepository.save(seat);
            log.info("Seat [id={}] successfully locked by user [id={}] until [{}]", seatId, userId, expiresAt);
            return savedSeat;
        }

        throw new BaseException(MessageType.SEAT_NOT_ELIGIBLE_FOR_LOCK, seat.getSeatCode(), seat.getStatus().name());
    }

    /**
     * Koltuk kilidini veritabanında serbest bırakır (AVAILABLE yapar).
     *
     * @param seatId  kilidi açılacak koltuk ID'si
     * @param userId  talep eden kullanıcı ID'si
     * @param isAdmin kullanıcının ADMIN olup olmadığı
     * @return kilidi açılmış {@link Seat} entity'si
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Seat unlockSeatInTransaction(UUID seatId, UUID userId, boolean isAdmin) {
        Seat seat = seatRepository.findById(seatId)
                .orElseThrow(() -> new BaseException(MessageType.SEAT_NOT_FOUND, "id", seatId.toString()));

        if (!SeatStatus.LOCKED.equals(seat.getStatus())) {
            log.warn("Fail-Secure: Cannot unlock seat [id={}] because its status is [{}]", seatId, seat.getStatus());
            throw new BaseException(MessageType.SEAT_NOT_ELIGIBLE_FOR_LOCK, seat.getSeatCode(), seat.getStatus().name());
        }

        // Sahiplik denetimi: Yalnızca kilitleyen kullanıcı veya ADMIN kilidi açabilir
        if (!isAdmin && (seat.getLockedBy() == null || !seat.getLockedBy().equals(userId))) {
            log.warn("Fail-Secure: User [id={}] is not authorized to unlock seat [id={}] owned by [{}]",
                    userId, seatId, seat.getLockedBy());
            throw new BaseException(MessageType.SEAT_UNLOCK_FORBIDDEN, seat.getSeatCode());
        }

        seat.releaseLock();
        Seat savedSeat = seatRepository.save(seat);
        log.info("Seat [id={}] unlocked successfully by user [id={}] (isAdmin={})", seatId, userId, isAdmin);
        return savedSeat;
    }

    /**
     * Zaman aşımına uğramış tek bir koltuğun kilidini atomik transaction içinde serbest bırakır.
     *
     * @param seatId zaman aşımı kontrolü yapılacak koltuk ID'si
     * @return kilit serbest bırakıldıysa {@code true}, aksi halde {@code false}
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean releaseSingleExpiredLockInTransaction(UUID seatId) {
        Seat seat = seatRepository.findById(seatId).orElse(null);
        if (seat != null && SeatStatus.LOCKED.equals(seat.getStatus()) && seat.isLockExpired()) {
            seat.releaseLock();
            seatRepository.save(seat);
            log.info("Seat lock expired and released for seat=[{}]", seat.getId());
            return true;
        }
        return false;
    }
}
