package com.eyyupcankat.ticketreservation.ticket.repository;

import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Enterprise Spring Data JPA Repository interface for OutboxEvent entity.
 * Supports polling pending outbox events ordered by creation date to guarantee Dual-Write consistency.
 */
@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    /**
     * Retrieves outbox events by status ordered by creation timestamp ascending.
     * Uses composite index (status, created_at) defined in V3 migration for maximum polling performance.
     */
    List<OutboxEvent> findByStatusOrderByCreatedAtAsc(OutboxStatus status, Pageable pageable);

    /**
     * Finds all outbox events matching the specified status.
     */
    List<OutboxEvent> findByStatus(OutboxStatus status);

    /**
     * Finds all outbox events related to a specific domain aggregate (e.g., ticket ID).
     */
    List<OutboxEvent> findByAggregateTypeAndAggregateId(String aggregateType, UUID aggregateId);

    /**
     * Counts the number of outbox events in a specific status (e.g. monitoring PENDING or FAILED events).
     */
    long countByStatus(OutboxStatus status);
}
