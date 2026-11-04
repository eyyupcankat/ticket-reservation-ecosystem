package com.eyyupcankat.ticketreservation.seat.dto;

import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Response DTO exposing seat details including optimistic locking version.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SeatResponseDto {

    private UUID id;
    private UUID eventId;
    private String seatCode;
    private BigDecimal price;
    private SeatStatus status;
    private Long version;
}
