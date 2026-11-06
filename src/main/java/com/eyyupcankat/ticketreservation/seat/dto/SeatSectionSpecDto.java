package com.eyyupcankat.ticketreservation.seat.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.List;

/**
 * Configuration specification for a seat section / tier.
 * Supports:
 * 1. Variable row layouts via {@code rows} (e.g. Row A: 10 seats, Row B: 12 seats in amphitheaters).
 * 2. Uniform row-based numbering via {@code rowCount} & {@code seatsPerRow} (e.g., VIP-A-1).
 * 3. General category / standing numbering via {@code seatsPerRow} with {@code rowCount = 0} (e.g., GA-1).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SeatSectionSpecDto {

    @NotBlank(message = "Section code cannot be blank")
    private String sectionCode;

    /**
     * Optional custom row configurations. If provided, overrides uniform row generation.
     */
    private List<@Valid SeatRowSpecDto> rows;

    /**
     * Uniform row count (used when {@code rows} is not provided).
     */
    @Min(value = 0, message = "Row count must be 0 or greater")
    private Integer rowCount;

    /**
     * Number of seats per row (uniform layout) or total section capacity (general admission).
     */
    @Min(value = 1, message = "Seats per row must be at least 1")
    private Integer seatsPerRow;

    @NotNull(message = "Price is required for section")
    @DecimalMin(value = "0.0", message = "Price must be equal or greater than 0")
    private BigDecimal price;

    /**
     * Validates that either explicit custom rows or uniform seatsPerRow is configured.
     */
    @AssertTrue(message = "Section must specify either custom 'rows' or 'seatsPerRow'")
    public boolean isSectionConfigurationValid() {
        boolean hasRows = rows != null && !rows.isEmpty();
        boolean hasSeatsPerRow = seatsPerRow != null && seatsPerRow > 0;
        return hasRows || hasSeatsPerRow;
    }

    /**
     * Calculates the total seat count for this section across all configuration styles.
     */
    public int calculateTotalSeats() {
        if (rows != null && !rows.isEmpty()) {
            return rows.stream()
                    .filter(r -> r.getSeatCount() != null && r.getSeatCount() > 0)
                    .mapToInt(SeatRowSpecDto::getSeatCount)
                    .sum();
        }
        if (seatsPerRow == null || seatsPerRow <= 0) {
            return 0;
        }
        if (rowCount != null && rowCount > 0) {
            return rowCount * seatsPerRow;
        }
        return seatsPerRow;
    }
}
