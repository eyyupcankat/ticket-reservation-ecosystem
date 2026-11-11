package com.eyyupcankat.ticketreservation.event.repository;

import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Enterprise Spring Data JPA Repository interface for Event entity.
 * Supports dynamic filtering via JpaSpecificationExecutor.
 */
@Repository
public interface EventRepository extends JpaRepository<Event, UUID>, JpaSpecificationExecutor<Event> {

    Page<Event> findByStatus(EventStatus status, Pageable pageable);

    Page<Event> findByUserId(UUID userId, Pageable pageable);

    List<Event> findByVenueId(UUID venueId);

    Page<Event> findByVenueId(UUID venueId, Pageable pageable);

    List<Event> findByVenueIdAndStatus(UUID venueId, EventStatus status);

    Page<Event> findByNameContainingIgnoreCaseAndStatus(String name, EventStatus status, Pageable pageable);

    Page<Event> findByDateBetweenAndStatus(LocalDateTime start, LocalDateTime end, EventStatus status, Pageable pageable);

    /**
     * Belirtilen mekan ve zaman aralığında çakışan başka bir aktif etkinliğin bulunup bulunmadığını
     * matematiksel aralık kesişimi (Allen's Interval Overlap) ile sorgular.
     *
     * <p><b>Kesişim Mantığı:</b>
     * İki aralık [date, endDate) ve [newStartDate, newEndDate) çakışır <=> (e.date < :newEndDate AND e.endDate > :newStartDate).
     * İptal edilmiş (CANCELLED) veya silinmiş (isDeleted=true) etkinlikler çakışma sayılmaz.
     *
     * @param venueId        mekan UUID
     * @param newStartDate   yeni etkinliğin başlangıç zamanı
     * @param newEndDate     yeni etkinliğin bitiş zamanı
     * @param excludeEventId güncelleme anında kendisini hariç tutmak için etkinlik UUID (yeni kayıtta null)
     * @return çakışma varsa {@code true}, aksi halde {@code false}
     */
    @Query("SELECT COUNT(e) > 0 FROM Event e WHERE e.venueId = :venueId " +
           "AND e.isDeleted = false AND e.status != 'CANCELLED' " +
           "AND (:excludeEventId IS NULL OR e.id != :excludeEventId) " +
           "AND (e.date < :newEndDate AND e.endDate > :newStartDate)")
    boolean existsConflictingEvents(
            @Param("venueId") UUID venueId,
            @Param("newStartDate") LocalDateTime newStartDate,
            @Param("newEndDate") LocalDateTime newEndDate,
            @Param("excludeEventId") UUID excludeEventId);
}
