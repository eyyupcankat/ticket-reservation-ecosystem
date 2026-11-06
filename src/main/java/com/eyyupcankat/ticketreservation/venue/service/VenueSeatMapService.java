package com.eyyupcankat.ticketreservation.venue.service;

import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapResponseDto;

import java.util.UUID;

/**
 * Service contract for managing massive MongoDB venue seat maps (e.g. 50,000 seats).
 *
 * <p>Polyglot Persistence Mimarisi:
 * - Mekan üst verileri (ad, şehir, adres) PostgreSQL'de tutulur.
 * - Dev salon krokileri (50.000 koltuklu kompleks JSON hiyerarşisi) MongoDB'de tutulur.
 *   Böylece ilişkisel veritabanında satır şişmesi (bloat) ve pahalı JOIN'ler engellenir.
 */
public interface VenueSeatMapService {

    /**
     * Belirtilen mekana ait salon krokisini kaydeder veya günceller (Upsert).
     *
     * <p>İş Kuralları:
     * 1. Mekan ilişkisel veritabanında (PostgreSQL) mevcut olmalıdır → Yoksa {@code VENUE_NOT_FOUND}.
     * 2. Mevcut bir kroki varsa güncellenir, yoksa yeni kayıt açılır (Idempotent Upsert).
     *
     * @param venueId    mekan UUID'si
     * @param requestDto kroki JSON içeriği
     * @return kaydedilen/güncellenen kroki yanıt DTO'su
     */
    VenueSeatMapResponseDto saveOrUpdateSeatMap(UUID venueId, VenueSeatMapRequestDto requestDto);

    /**
     * Belirtilen mekana ait salon krokisini getirir.
     *
     * <p>İş Kuralları:
     * 1. Mekan PostgreSQL'de mevcut olmalıdır → Yoksa {@code VENUE_NOT_FOUND}.
     * 2. Mekana ait MongoDB krokisi bulunmalıdır → Yoksa {@code VENUE_SEAT_MAP_NOT_FOUND}.
     *
     * @param venueId mekan UUID'si
     * @return bulunan kroki yanıt DTO'su
     */
    VenueSeatMapResponseDto getSeatMapByVenueId(UUID venueId);

    /**
     * Belirtilen mekana ait salon krokisini siler.
     *
     * @param venueId mekan UUID'si
     */
    void deleteSeatMapByVenueId(UUID venueId);
}

