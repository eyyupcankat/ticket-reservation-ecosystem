package com.eyyupcankat.ticketreservation.ticket.repository;

import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Enterprise Spring Data JPA Repository interface for Ticket entity.
 */
@Repository
public interface TicketRepository extends JpaRepository<Ticket, UUID> {

    Page<Ticket> findByUserId(UUID userId, Pageable pageable);

    Optional<Ticket> findBySeatId(UUID seatId);

    Optional<Ticket> findByQrCodeHash(String qrCodeHash);

    Page<Ticket> findByEventIdAndStatus(UUID eventId, TicketStatus status, Pageable pageable);

    boolean existsBySeatId(UUID seatId);
}
