package com.eyyupcankat.ticketreservation.seat.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Request payload for bulk generating seats for an event.
 * Supports both section/tier-based configurations and legacy flat seat generation.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SeatBulkCreateRequestDto {

    @NotNull(message = "Event ID is required")
    private UUID eventId;

    @Min(value = 1, message = "Total seats must be at least 1")
    @Max(value = 100000, message = "Total seats cannot exceed 100,000 per request")
    private Integer totalSeats;

    @DecimalMin(value = "0.0", inclusive = false, message = "Base price must be greater than 0")
    private BigDecimal basePrice;

    @Builder.Default
    private String seatCodePrefix = "SEAT";

    private List<@Valid SeatSectionSpecDto> sections;

    /**
     * Ensures that either sections are provided or both totalSeats and basePrice are provided.
     */
    @AssertTrue(message = "Either sections or both totalSeats and basePrice must be provided")
    public boolean isValidSpecification() {
        boolean hasSections = sections != null && !sections.isEmpty();
        boolean hasFlat = totalSeats != null && basePrice != null;
        return hasSections || hasFlat;
    }
}
