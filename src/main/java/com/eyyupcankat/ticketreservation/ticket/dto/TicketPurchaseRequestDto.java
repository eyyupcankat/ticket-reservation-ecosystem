package com.eyyupcankat.ticketreservation.ticket.dto;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/**
 * Request payload for purchasing a ticket.
 * Purchase price is intentionally NOT accepted from the client to prevent Price Tampering attacks.
 * The server securely resolves the seat's price and evaluates active dynamic pricing strategies.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TicketPurchaseRequestDto {

    @NotNull(message = "User ID is required")
    private UUID userId;

    @NotNull(message = "Seat ID is required")
    private UUID seatId;

    @NotNull(message = "Event ID is required")
    private UUID eventId;
}
