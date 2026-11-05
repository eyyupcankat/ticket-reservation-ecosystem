package com.eyyupcankat.ticketreservation.event.repository;

import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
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
}
