package com.eyyupcankat.ticketreservation.venue.repository;

import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/**
 * Enterprise Spring Data JPA Repository interface for Venue entity.
 */
@Repository
public interface VenueRepository extends JpaRepository<Venue, UUID>, JpaSpecificationExecutor<Venue> {

    Optional<Venue> findByName(String name);

    Optional<Venue> findByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCase(String name);

    boolean existsByCityIgnoreCaseAndAddressIgnoreCase(String city, String address);

    boolean existsByCityIgnoreCaseAndAddressIgnoreCaseAndCreatedBy(String city, String address, String createdBy);

    boolean existsByCityIgnoreCaseAndAddressIgnoreCaseAndCreatedByIn(String city, String address, Collection<String> createdByList);

    boolean existsByCityIgnoreCaseAndAddressIgnoreCaseAndCreatedByInAndIdNot(String city, String address, Collection<String> createdByList, UUID id);

    boolean existsByCityIgnoreCaseAndAddressIgnoreCaseAndCreatedByAndIdNot(String city, String address, String createdBy, UUID id);

    Page<Venue> findByCityIgnoreCase(String city, Pageable pageable);

    Page<Venue> findByNameContainingIgnoreCase(String name, Pageable pageable);

    Page<Venue> findByNameContainingIgnoreCaseAndCityIgnoreCase(String name, String city, Pageable pageable);
}
