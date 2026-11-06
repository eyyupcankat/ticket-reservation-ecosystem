package com.eyyupcankat.ticketreservation.venue.controller;

import com.eyyupcankat.ticketreservation.common.response.PageResponse;
import com.eyyupcankat.ticketreservation.venue.dto.VenueCreateRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueResponseDto;
import com.eyyupcankat.ticketreservation.venue.service.VenueService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Venue domain REST API uç noktaları.
 *
 * <p>SRP: Yalnızca HTTP katmanı sorumluluğu taşır.
 * İş mantığı {@code VenueService}'e delege edilir.
 * Dönüş değerleri {@code GlobalResponseHandler} ile otomatik zarflanır.
 */
@RestController
@RequestMapping("/api/v1/venues")
@RequiredArgsConstructor
public class VenueController {

    private final VenueService venueService;

    /**
     * POST /api/v1/venues → Yeni mekan kaydı.
     *
     * <p>Validation: @NotBlank → name, city, address alanları boş olamaz.
     * Aynı isimde mekan varsa servis katmanı DATA_INTEGRITY_VIOLATION fırlatır
     * ve GlobalExceptionHandler 409 Conflict döner.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public VenueResponseDto createVenue(@Valid @RequestBody VenueCreateRequestDto requestDto) {
        return venueService.createVenue(requestDto);
    }

    /**
     * GET /api/v1/venues/{id} → ID ile mekan sorgulama.
     */
    @GetMapping("/{id}")
    public VenueResponseDto getVenueById(@PathVariable UUID id) {
        return venueService.getVenueById(id);
    }

    /**
     * GET /api/v1/venues?page=0&size=10 → Tüm mekanları sayfalı listele.
     */
    @GetMapping
    public PageResponse<VenueResponseDto> getAllVenues(Pageable pageable) {
        return PageResponse.of(venueService.getAllVenues(pageable));
    }

    /**
     * GET /api/v1/venues/by-city?city=Istanbul → Şehre göre mekanları sayfalı listele.
     */
    @GetMapping("/by-city")
    public PageResponse<VenueResponseDto> getVenuesByCity(@RequestParam String city, Pageable pageable) {
        return PageResponse.of(venueService.getVenuesByCity(city, pageable));
    }

    /**
     * DELETE /api/v1/venues/{id} → Mekanı soft-delete yap.
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteVenue(@PathVariable UUID id) {
        venueService.deleteVenue(id);
    }
}

