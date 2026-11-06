package com.eyyupcankat.ticketreservation.venue.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Request payload for saving or updating a venue seat map layout in MongoDB.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class VenueSeatMapRequestDto {

    @NotBlank(message = "Layout JSON cannot be blank")
    private String layoutJson;
}

