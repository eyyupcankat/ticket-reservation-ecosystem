package com.eyyupcankat.ticketreservation.seat.controller;

import com.eyyupcankat.ticketreservation.common.response.PageResponse;
import com.eyyupcankat.ticketreservation.seat.dto.SeatBulkCreateRequestDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatBulkCreateResponseDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatStatusChangeRequestDto;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.service.SeatGenerationService;
import com.eyyupcankat.ticketreservation.seat.service.SeatService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Seat domain REST API uç noktaları.
 *
 * <p><b>Mimari Prensipler & Güvenlik (RBAC & Sahiplik):</b>
 * <ul>
 *   <li><b>Halka Açık Uçlar:</b> Koltuk listeleme (filtreli/sayfalı), koltuk detay ve kalan koltuk sayısı halka açıktır.</li>
 *   <li><b>Toplu Koltuk Üretimi:</b> {@code POST /api/v1/seats/bulk} yalnızca {@code ADMIN} veya etkinliği oluşturan organizatör
 *       ({@code @securityService.isEventOrganizer(#requestDto.eventId)}) tarafından çalıştırılabilir.</li>
 *   <li><b>REST Normalizasyonu:</b> {@code /by-event/...} URI anti-pattern'leri kaldırılarak
 *       standart query parametreleri ({@code ?eventId=...&status=...}) yapısına geçilmiştir.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/seats")
@RequiredArgsConstructor
public class SeatController {

    private final SeatService seatService;
    private final SeatGenerationService seatGenerationService;

    /**
     * POST /api/v1/seats/bulk → Bir etkinlik için toplu koltuk üretir (JdbcTemplate.batchUpdate).
     * Yalnızca ADMIN veya ilgili etkinliğin organizatörü çağırabilir.
     *
     * @param requestDto toplu üretim parametreleri (eventId, basePrice, section listesi vb.)
     * @return üretim özeti DTO'su
     */
    @PostMapping("/bulk")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN') or @securityService.isEventOrganizer(#requestDto.eventId)")
    public SeatBulkCreateResponseDto generateBulkSeats(@Valid @RequestBody SeatBulkCreateRequestDto requestDto) {
        return seatGenerationService.generateSeats(requestDto);
    }

    /**
     * GET /api/v1/seats?eventId=...&status=...&page=0&size=20
     * Etkinlik koltuklarını isteğe bağlı statü filtresiyle sayfalı olarak listeler. Halka açıktır.
     *
     * @param eventId  etkinlik UUID (opsiyonel)
     * @param status   koltuk statüsü filtresi (opsiyonel)
     * @param pageable sayfa parametreleri
     * @return sayfalanmış koltuk listesi
     */
    @GetMapping
    public PageResponse<SeatResponseDto> getSeats(
            @RequestParam(required = false) UUID eventId,
            @RequestParam(required = false) SeatStatus status,
            Pageable pageable) {
        return PageResponse.of(seatService.getSeats(eventId, status, pageable));
    }

    /**
     * GET /api/v1/seats/{id} → ID ile koltuk sorgulama. Halka açıktır.
     *
     * @param id koltuk UUID
     * @return koltuk detay DTO'su
     */
    @GetMapping("/{id}")
    public SeatResponseDto getSeatById(@PathVariable UUID id) {
        return seatService.getSeatById(id);
    }

    /**
     * GET /api/v1/seats/available-count?eventId=...
     * Etkinlikteki müsait (AVAILABLE) koltuk sayısını döner. Halka açıktır.
     *
     * @param eventId etkinlik UUID
     * @return müsait koltuk sayısı
     */
    @GetMapping("/available-count")
    public long countAvailableSeats(@RequestParam UUID eventId) {
        return seatService.countAvailableSeats(eventId);
    }

    /**
     * PATCH /api/v1/seats/{id}/status → Koltuk statüsünü günceller (State Pattern).
     * Yalnızca ADMIN veya etkinliğin sahibi organizatör koltuğu bloke edebilir ya da blokesini kaldırabilir.
     *
     * @param id         koltuk UUID
     * @param requestDto hedef statü bilgisi
     * @return güncellenmiş koltuk DTO'su
     */
    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN') or @securityService.isSeatEventOrganizer(#id)")
    public SeatResponseDto updateSeatStatus(
            @PathVariable UUID id,
            @Valid @RequestBody SeatStatusChangeRequestDto requestDto) {
        return seatService.updateSeatStatus(id, requestDto);
    }
}
