package com.eyyupcankat.ticketreservation.event.controller;

import com.eyyupcankat.ticketreservation.common.response.PageResponse;
import com.eyyupcankat.ticketreservation.event.dto.EventCreateRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventFilterRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventResponseDto;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.service.EventService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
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
 * Event domain REST API uç noktaları.
 *
 * <p>Mimari Notlar:
 * - POST /events: Yeni etkinlik → Organizatör ve tarih iş kuralları servis katmanında.
 * - PATCH /events/{id}/status: Kısmi güncelleme (yalnızca statü).
 *   PUT yerine PATCH kullanıyoruz çünkü kaynağın tamamını değil yalnızca
 *   bir alanını değiştiriyoruz → REST semantik doğruluğu.
 * - Servis katmanı CANCELLED etkinliğin değiştirilmesini engeller.
 */
@RestController
@RequestMapping("/api/v1/events")
@RequiredArgsConstructor
public class EventController {

    private final EventService eventService;

    /**
     * POST /api/v1/events → Yeni etkinlik oluşturma.
     *
     * <p>DTO validasyonları:
     * - userId: @NotNull
     * - name: @NotBlank
     * - date: @NotNull + @Future (geçmiş tarih kabul edilmez)
     * - venueInfoValid: @AssertTrue (ya venueId ya da venueName+venueAddress gerekli)
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public EventResponseDto createEvent(@Valid @RequestBody EventCreateRequestDto requestDto) {
        return eventService.createEvent(requestDto);
    }

    /**
     * GET /api/v1/events/{id} → ID ile etkinlik sorgulama.
     */
    @GetMapping("/{id}")
    public EventResponseDto getEventById(@PathVariable UUID id) {
        return eventService.getEventById(id);
    }

    /**
     * GET /api/v1/events?name=...&venueName=...&startDateFrom=...&status=...&page=0&size=10
     * Dinamik filtre kriterlerine ve sayfalama parametrelerine göre etkinlikleri listeler.
     */
    @GetMapping
    public PageResponse<EventResponseDto> getAllEvents(
            @ModelAttribute EventFilterRequestDto filter,
            Pageable pageable) {
        return PageResponse.of(eventService.searchEvents(filter, pageable));
    }

    /**
     * GET /api/v1/events/by-status?status=PUBLISHED → Statüye göre sayfalı filtreleme.
     *
     * <p>Spring enum conversion: "PUBLISHED" string'i otomatik olarak
     * {@code EventStatus.PUBLISHED} enum'ına dönüştürülür.
     * Geçersiz değerde {@code MethodArgumentTypeMismatchException} fırlar.
     */
    @GetMapping("/by-status")
    public PageResponse<EventResponseDto> getEventsByStatus(
            @RequestParam EventStatus status, Pageable pageable) {
        return PageResponse.of(eventService.getEventsByStatus(status, pageable));
    }

    /**
     * PATCH /api/v1/events/{id}/status?status=PUBLISHED → Etkinlik statüsünü güncelle.
     *
     * <p>PATCH (PUT değil): Yalnızca statü alanı güncelleniyor.
     * İş Kuralı: CANCELLED etkinlik tekrar aktif yapılamaz (servis katmanı korur).
     */
    @PatchMapping("/{id}/status")
    public EventResponseDto updateEventStatus(
            @PathVariable UUID id, @RequestParam EventStatus status) {
        return eventService.updateEventStatus(id, status);
    }

    /**
     * DELETE /api/v1/events/{id} → Etkinliği soft-delete yap.
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteEvent(@PathVariable UUID id) {
        eventService.deleteEvent(id);
    }
}

