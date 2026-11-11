package com.eyyupcankat.ticketreservation.ticket.repository;

import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Enterprise Spring Data JPA Repository interface for Ticket entity.
 */
@Repository
public interface TicketRepository extends JpaRepository<Ticket, UUID>, JpaSpecificationExecutor<Ticket> {

    List<Ticket> findByUserId(UUID userId);

    Page<Ticket> findByUserId(UUID userId, Pageable pageable);

    List<Ticket> findByEventId(UUID eventId);

    Page<Ticket> findByEventId(UUID eventId, Pageable pageable);

    Page<Ticket> findByUserIdAndEventId(UUID userId, UUID eventId, Pageable pageable);

    boolean existsByUserIdAndEventId(UUID userId, UUID eventId);

    Optional<Ticket> findBySeatId(UUID seatId);

    Optional<Ticket> findByQrCodeHash(String qrCodeHash);

    List<Ticket> findByStatus(TicketStatus status);

    Page<Ticket> findByEventIdAndStatus(UUID eventId, TicketStatus status, Pageable pageable);

    boolean existsBySeatId(UUID seatId);
}
