package com.eyyupcankat.ticketreservation.event.dto;

import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Response DTO exposing event details.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EventResponseDto {

    private UUID id;
    private UUID userId;
    private UUID venueId;
    private String venueName;
    private String venueAddress;
    private String name;
    private LocalDateTime date;
    private LocalDateTime endDate;
    private EventMetadataDto eventDetails;

    @JsonProperty("isVerified")
    private boolean isVerified;

    private EventStatus status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
