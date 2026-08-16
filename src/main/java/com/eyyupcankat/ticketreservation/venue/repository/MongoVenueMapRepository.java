package com.eyyupcankat.ticketreservation.venue.repository;

import com.eyyupcankat.ticketreservation.venue.entity.MongoVenueSeatMap;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data MongoDB Repository interface for storing and retrieving venue seat maps.
 */
@Repository
public interface MongoVenueMapRepository extends MongoRepository<MongoVenueSeatMap, String> {

    Optional<MongoVenueSeatMap> findByVenueId(UUID venueId);

    boolean existsByVenueId(UUID venueId);
}
