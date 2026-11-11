package com.eyyupcankat.ticketreservation.event.dto;

import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Request payload for creating an event.
 * Enforces strict DDD and data integrity: an event must reference a registered venue (venueId).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EventCreateRequestDto {

    @NotNull(message = "Organizer ID (userId) is required")
    private UUID userId;

    @NotNull(message = "Venue ID is required")
    private UUID venueId;

    @NotBlank(message = "Event name cannot be blank")
    private String name;

    @NotNull(message = "Event date is required")
    @Future(message = "Event date must be in the future")
    private LocalDateTime date;

    @NotNull(message = "Event end date is required")
    @Future(message = "Event end date must be in the future")
    private LocalDateTime endDate;

    private EventMetadataDto eventDetails;

    @Builder.Default
    private EventStatus status = EventStatus.DRAFT;

    @AssertTrue(message = "Event end date must be after event start date")
    public boolean isEndDateAfterStartDate() {
        if (date == null || endDate == null) {
            return true;
        }
        return endDate.isAfter(date);
    }
}
