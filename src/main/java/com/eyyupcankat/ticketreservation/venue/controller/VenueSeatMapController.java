package com.eyyupcankat.ticketreservation.venue.controller;

import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapResponseDto;
import com.eyyupcankat.ticketreservation.venue.service.VenueSeatMapService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * REST Controller for MongoDB Venue Seat Map operations.
 *
 * <p>Endpoints:
 * <ul>
 *   <li>PUT /api/v1/venues/{id}/seat-map: 50.000 koltuklu salon krokisini kaydeder veya günceller (Upsert). {@code ADMIN} veya mekan sahibi yetkilidir.</li>
 *   <li>GET /api/v1/venues/{id}/seat-map: Mekanın salon krokisini döner. Halka açıktır.</li>
 *   <li>DELETE /api/v1/venues/{id}/seat-map: Mekanın salon krokisini siler. {@code ADMIN} veya mekan sahibi yetkilidir.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/venues/{id}/seat-map")
@RequiredArgsConstructor
public class VenueSeatMapController {

    private final VenueSeatMapService venueSeatMapService;

    /**
     * PUT /api/v1/venues/{id}/seat-map → Salon krokisini kaydet veya güncelle (Upsert).
     * Yalnızca ADMIN veya mekanı oluşturan sahip yetkilidir.
     *
     * @param id         mekan UUID
     * @param requestDto kroki payload'ı
     * @return kaydedilen kroki DTO'su
     */
    @PutMapping
    @PreAuthorize("hasRole('ADMIN') or @securityService.isVenueOwner(#id)")
    public VenueSeatMapResponseDto saveOrUpdateSeatMap(
            @PathVariable UUID id,
            @Valid @RequestBody VenueSeatMapRequestDto requestDto) {
        return venueSeatMapService.saveOrUpdateSeatMap(id, requestDto);
    }

    /**
     * GET /api/v1/venues/{id}/seat-map → Mekanın salon krokisini getirir. Halka açıktır.
     *
     * @param id mekan UUID
     * @return salon krokisi DTO'su
     */
    @GetMapping
    public VenueSeatMapResponseDto getSeatMapByVenueId(@PathVariable UUID id) {
        return venueSeatMapService.getSeatMapByVenueId(id);
    }

    /**
     * DELETE /api/v1/venues/{id}/seat-map → Mekanın salon krokisini siler.
     * Yalnızca ADMIN veya mekanı oluşturan sahip yetkilidir.
     *
     * @param id mekan UUID
     */
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN') or @securityService.isVenueOwner(#id)")
    public void deleteSeatMapByVenueId(@PathVariable UUID id) {
        venueSeatMapService.deleteSeatMapByVenueId(id);
    }
}
