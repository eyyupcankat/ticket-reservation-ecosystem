package com.eyyupcankat.ticketreservation.venue.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/**
 * Response DTO exposing venue seat map metadata and layout JSON stored in MongoDB.
 *
 * <p>Güvenlik & Temiz Mimari (Information Exposure & Leaky Abstraction):
 * - MongoDB'nin dahili doküman birincil anahtarı (BSON _id) istemciye sızdırılmaz.
 * - İstemci için tek geçerli referans anahtarı ilişkili mekanın kimliğidir (venueId).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class VenueSeatMapResponseDto {

    private UUID venueId;
    private String layoutJson;
}
