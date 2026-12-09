package com.eyyupcankat.ticketreservation.seat.repository;

import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Enterprise Spring Data JPA Repository interface for Seat entity.
 */
@Repository
public interface SeatRepository extends JpaRepository<Seat, UUID> {

    List<Seat> findByEventId(UUID eventId);

    Page<Seat> findByEventId(UUID eventId, Pageable pageable);

    Optional<Seat> findByEventIdAndSeatCode(UUID eventId, String seatCode);

    List<Seat> findByEventIdAndStatus(UUID eventId, SeatStatus status);

    Page<Seat> findByEventIdAndStatus(UUID eventId, SeatStatus status, Pageable pageable);

    List<Seat> findByStatus(SeatStatus status);

    Page<Seat> findByStatus(SeatStatus status, Pageable pageable);

    /**
     * Süresi dolmuş kilitli koltukları composite index (idx_seats_status_lock_expires) kullanarak sorgular.
     *
     * @param status koltuk durumu (LOCKED)
     * @param now karşılaştırma anı (Instant.now())
     * @return süresi dolmuş kilitli koltuklar listesi
     */
    List<Seat> findByStatusAndLockExpiresAtBefore(SeatStatus status, Instant now);

    /**
     * Süresi dolmuş kilitli koltukları bellek güvenliği (OOM koruması) ve zaman sınırlı batch işleme için
     * {@link Pageable} ile sınırlandırarak composite index ({@code idx_seats_status_lock_expires}) üzerinden sorgular.
     *
     * <p><b>Neden Pageable Versiyonu Kullanılır?</b>
     * Yüksek hacimli etkinliklerde on binlerce koltuğun kilidi aynı anda dolduğunda tüm kayıtları tek seferde
     * heap belleğine çekmek yerine kontrollü paketler (örn. 500 kayıtlık batch) halinde işlenmesini sağlar.
     *
     * @param status   koltuk durumu (LOCKED)
     * @param now      karşılaştırma anı ({@code Instant.now()})
     * @param pageable sayfa boyutu ve sınır bilgisi (örn. {@code PageRequest.of(0, 500)})
     * @return belirtilen batch boyutunda süresi dolmuş kilitli koltuklar listesi
     */
    List<Seat> findByStatusAndLockExpiresAtBefore(SeatStatus status, Instant now, Pageable pageable);

    long countByEventId(UUID eventId);

    long countByEventIdAndStatus(UUID eventId, SeatStatus status);

    boolean existsByEventId(UUID eventId);

    boolean existsByEventIdAndSeatCode(UUID eventId, String seatCode);
}
