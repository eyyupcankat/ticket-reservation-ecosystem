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
 * Enforces cross-field validation: an event must either reference a registered venue (venueId)
 * or supply both ad-hoc venueName and venueAddress.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EventCreateRequestDto {

    @NotNull(message = "Organizer ID (userId) is required")
    private UUID userId;

    private UUID venueId;

    private String venueName;

    private String venueAddress;

    @NotBlank(message = "Event name cannot be blank")
    private String name;

    @NotNull(message = "Event date is required")
    @Future(message = "Event date must be in the future")
    private LocalDateTime date;

    private String eventDetails;

    @Builder.Default
    private EventStatus status = EventStatus.DRAFT;

    /**
     * Cross-field validation guaranteeing that either a registered venue ID
     * or complete custom venue details (name + address) are supplied.
     */
    @AssertTrue(message = "Either venueId or both venueName and venueAddress must be provided")
    public boolean isVenueInfoValid() {
        boolean hasVenueId = this.venueId != null;
        boolean hasAdHocVenue = (this.venueName != null && !this.venueName.isBlank())
                && (this.venueAddress != null && !this.venueAddress.isBlank());
        return hasVenueId || hasAdHocVenue;
    }
}
