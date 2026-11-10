package com.eyyupcankat.ticketreservation.venue.controller;

import com.eyyupcankat.ticketreservation.common.response.PageResponse;
import com.eyyupcankat.ticketreservation.venue.dto.VenueCreateRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueResponseDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueUpdateRequestDto;
import com.eyyupcankat.ticketreservation.venue.service.VenueService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Venue domain REST API uç noktaları.
 *
 * <p><b>Mimari Prensipler & Güvenlik (RBAC & Ownership):</b>
 * <ul>
 *   <li><b>Halka Açık Uçlar:</b> Mekan sorgulama (GET) uçları ziyaretçiler ve alıcılar için halka açıktır (Public).</li>
 *   <li><b>Mekan Oluşturma:</b> {@code POST /api/v1/venues} yalnızca {@code ORGANIZER} veya {@code ADMIN} rolleri tarafından çağrılabilir.</li>
 *   <li><b>Mekan Silme:</b> {@code DELETE /api/v1/venues/{id}} yalnızca {@code ADMIN} veya mekanı oluşturan sahip
 *       ({@code @securityService.isVenueOwner(#id)}) tarafından çalıştırılabilir.</li>
 *   <li><b>REST Normalizasyonu:</b> {@code /by-city} anti-pattern'i kaldırılarak query parametreleri ({@code ?name=...&city=...}) yapısına geçilmiştir.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/venues")
@RequiredArgsConstructor
public class VenueController {

    private final VenueService venueService;

    /**
     * POST /api/v1/venues → Yeni mekan kaydı oluşturur.
     * Yalnızca ORGANIZER veya ADMIN rolüne sahip kullanıcılar mekan oluşturabilir.
     *
     * @param requestDto mekan oluşturma verileri
     * @return oluşturulan mekan DTO'su
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public VenueResponseDto createVenue(@Valid @RequestBody VenueCreateRequestDto requestDto) {
        return venueService.createVenue(requestDto);
    }

    /**
     * GET /api/v1/venues/{id} → ID ile mekan detayını getirir. Halka açıktır.
     *
     * @param id mekan UUID
     * @return mekan DTO'su
     */
    @GetMapping("/{id}")
    public VenueResponseDto getVenueById(@PathVariable UUID id) {
        return venueService.getVenueById(id);
    }

    /**
     * GET /api/v1/venues?name=...&city=...&page=0&size=10 → Mekanları sayfalı listeler. Halka açıktır.
     *
     * @param name     aranacak mekan adı (opsiyonel)
     * @param city     aranacak şehir (opsiyonel)
     * @param pageable sayfalama parametreleri
     * @return sayfalanmış mekan listesi
     */
    @GetMapping
    public PageResponse<VenueResponseDto> getAllVenues(
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String city,
            Pageable pageable) {
        return PageResponse.of(venueService.getVenues(name, city, pageable));
    }

    /**
     * DELETE /api/v1/venues/{id} → Mekanı mantıksal (soft-delete) olarak siler.
     * Yalnızca ADMIN veya mekanı oluşturan organizatör silebilir.
     *
     * @param id silinecek mekan UUID
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN') or @securityService.isVenueOwner(#id)")
    public void deleteVenue(@PathVariable UUID id) {
        venueService.deleteVenue(id);
    }

    /**
     * PUT /api/v1/venues/{id} → Mekan bilgilerini günceller.
     * Yalnızca mekanı oluşturan sahip veya sistem yöneticisi (ADMIN) güncelleyebilir.
     *
     * @param id         güncellenecek mekan UUID
     * @param requestDto güncellenecek mekan verileri
     * @return güncellenmiş mekan yanıt DTO'su
     */
    @PutMapping("/{id}")
    @PreAuthorize("@securityService.isVenueOwner(#id)")
    public VenueResponseDto updateVenue(
            @PathVariable UUID id,
            @Valid @RequestBody VenueUpdateRequestDto requestDto) {
        return venueService.updateVenue(id, requestDto);
    }
}
