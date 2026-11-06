package com.eyyupcankat.ticketreservation.seat.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Specification for an individual row within a section.
 * Supports custom row labels (e.g. "A", "BALCONY-1"), variable seat counts
 * (e.g. Row A: 10 seats, Row B: 12 seats in amphitheater layouts),
 * and optional row-level price overrides.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SeatRowSpecDto {

    /**
     * Optional custom row label (e.g. "A", "B", "BALCONY", "LOGE-1").
     * If blank or null, will be automatically derived from the row index (A, B, C...).
     */
    private String rowLabel;

    /**
     * Number of seats in this specific row.
     */
    @NotNull(message = "Seat count is required for row")
    @Min(value = 1, message = "Row seat count must be at least 1")
    private Integer seatCount;

    /**
     * Optional price override for this row.
     * If null, falls back to the section base price.
     */
    @DecimalMin(value = "0.0", message = "Row price override must be equal or greater than 0")
    private BigDecimal price;
}

