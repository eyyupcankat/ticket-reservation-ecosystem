package com.eyyupcankat.ticketreservation.venue.controller;

import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapResponseDto;
import com.eyyupcankat.ticketreservation.venue.service.VenueSeatMapService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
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
 * - PUT /api/v1/venues/{id}/seat-map: 50.000 koltuklu salon krokisini kaydeder veya günceller (Upsert).
 * - GET /api/v1/venues/{id}/seat-map: Mekanın salon krokisini döner.
 * - DELETE /api/v1/venues/{id}/seat-map: Mekanın salon krokisini siler.
 */
@RestController
@RequestMapping("/api/v1/venues/{id}/seat-map")
@RequiredArgsConstructor
public class VenueSeatMapController {

    private final VenueSeatMapService venueSeatMapService;

    /**
     * PUT /api/v1/venues/{id}/seat-map → Salon krokisini kaydet veya güncelle (Upsert).
     *
     * <p>REST standardı gereği kaynak mevcutsa güncelleyen, yoksa oluşturan
     * idempotent işlemler için PUT tercih edilir.
     */
    @PutMapping
    public VenueSeatMapResponseDto saveOrUpdateSeatMap(
            @PathVariable UUID id,
            @Valid @RequestBody VenueSeatMapRequestDto requestDto) {
        return venueSeatMapService.saveOrUpdateSeatMap(id, requestDto);
    }

    /**
     * GET /api/v1/venues/{id}/seat-map → Mekanın salon krokisini getir.
     */
    @GetMapping
    public VenueSeatMapResponseDto getSeatMapByVenueId(@PathVariable UUID id) {
        return venueSeatMapService.getSeatMapByVenueId(id);
    }

    /**
     * DELETE /api/v1/venues/{id}/seat-map → Mekanın salon krokisini sil.
     */
    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteSeatMapByVenueId(@PathVariable UUID id) {
        venueSeatMapService.deleteSeatMapByVenueId(id);
    }
}

