package com.eyyupcankat.ticketreservation.seat.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/**
 * Response payload reporting the outcome of a bulk seat generation task.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SeatBulkCreateResponseDto {

    private UUID eventId;
    private int generatedCount;
    private String message;
}

