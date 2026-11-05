package com.eyyupcankat.ticketreservation.venue.repository;

import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Enterprise Spring Data JPA Repository interface for Venue entity.
 */
@Repository
public interface VenueRepository extends JpaRepository<Venue, UUID> {

    Optional<Venue> findByName(String name);

    Optional<Venue> findByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCase(String name);

    Page<Venue> findByCityIgnoreCase(String city, Pageable pageable);

    Page<Venue> findByNameContainingIgnoreCase(String name, Pageable pageable);
}
