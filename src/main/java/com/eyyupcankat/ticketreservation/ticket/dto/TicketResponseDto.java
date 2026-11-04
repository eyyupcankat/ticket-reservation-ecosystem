package com.eyyupcankat.ticketreservation.ticket.dto;

import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Enriched response DTO exposing purchased ticket details.
 * Includes both raw identifiers and composite display metadata (eventName, venueName, seatCode)
 * to avoid Chatty API roundtrips on frontend/mobile screens.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TicketResponseDto {

    private UUID id;
    private UUID userId;
    private UUID seatId;
    private UUID eventId;
    private String eventName;
    private LocalDateTime eventDate;
    private String venueName;
    private String seatCode;
    private BigDecimal purchasePrice;
    private String qrCodeHash;
    private String paymentTransId;
    private TicketStatus status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
