package com.eyyupcankat.ticketreservation.event.controller;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.response.PageResponse;
import com.eyyupcankat.ticketreservation.event.dto.EventCreateRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventFilterRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventResponseDto;
import com.eyyupcankat.ticketreservation.event.dto.EventStatusChangeRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventUpdateRequestDto;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.service.EventService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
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
 * Event domain REST API uç noktaları.
 *
 * <p><b>Mimari Notlar & Güvenlik (RBAC & Sahiplik):</b>
 * <ul>
 *   <li><b>Halka Açık Uçlar:</b> Etkinlik listeleme (filtreli/sayfalı) ve detay sorgulama halka açıktır.</li>
 *   <li><b>Etkinlik Oluşturma:</b> {@code POST /api/v1/events} yalnızca {@code ORGANIZER} veya {@code ADMIN} rolleri tarafından yapılabilir.</li>
 *   <li><b>Statü Güncelleme & Silme:</b> {@code PATCH /api/v1/events/{id}/status} ve {@code DELETE /api/v1/events/{id}}
 *       yalnızca {@code ADMIN} veya etkinliği oluşturan organizatör ({@code @securityService.isEventOrganizer(#id)}) tarafından çalıştırılabilir.</li>
 *   <li><b>REST Normalizasyonu:</b> {@code /by-status} URI anti-pattern'i kaldırılmış; {@code GET /api/v1/events} üzerinden
 *       dinamik query parametresi olarak işlenmesi sağlanmıştır.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/events")
@RequiredArgsConstructor
public class EventController {

    private final EventService eventService;

    /**
     * POST /api/v1/events → Yeni etkinlik oluşturma.
     * Yalnızca ORGANIZER veya ADMIN rolündeki kullanıcılar etkinlik oluşturabilir.
     *
     * @param requestDto etkinlik oluşturma payload'ı
     * @return oluşturulan etkinlik DTO'su
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public EventResponseDto createEvent(@Valid @RequestBody EventCreateRequestDto requestDto) {
        return eventService.createEvent(requestDto);
    }

    /**
     * GET /api/v1/events/{id} → ID ile etkinlik sorgulama. Halka açıktır.
     *
     * @param id etkinlik UUID
     * @return etkinlik yanıt DTO'su
     */
    @GetMapping("/{id}")
    public EventResponseDto getEventById(@PathVariable UUID id) {
        return eventService.getEventById(id);
    }

    /**
     * GET /api/v1/events?name=...&venueName=...&startDateFrom=...&status=...&page=0&size=10
     * Dinamik filtre kriterlerine ve sayfalama parametrelerine göre etkinlikleri listeler. Halka açıktır.
     *
     * @param filter   dinamik filtre kriter nesnesi
     * @param pageable sayfa bilgisi
     * @return sayfalanmış etkinlik listesi
     */
    @GetMapping
    public PageResponse<EventResponseDto> getAllEvents(
            @ModelAttribute EventFilterRequestDto filter,
            Pageable pageable) {
        return PageResponse.of(eventService.searchEvents(filter, pageable));
    }

    /**
     * PATCH /api/v1/events/{id}/status → Etkinlik statüsünü günceller (State Pattern).
     * Hem JSON Request Body (EventStatusChangeRequestDto) hem de Query Parameter (?status=...) destekler.
     * Yalnızca ADMIN veya etkinliğin sahibi organizatör güncelleyebilir.
     * SUSPENDED statüsünden PUBLISHED statüsüne geri dönüş yalnızca ADMIN yetkisindedir.
     *
     * @param id         etkinlik UUID
     * @param status     opsiyonel query param statüsü (geriye dönük uyumluluk)
     * @param requestDto hedef statü ve gerekçe bilgisi içeren opsiyonel gövde nesnesi
     * @return güncellenmiş etkinlik DTO'su
     */
    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN') or @securityService.isEventOrganizer(#id)")
    public EventResponseDto updateEventStatus(
            @PathVariable UUID id,
            @RequestParam(required = false) EventStatus status,
            @Valid @RequestBody(required = false) EventStatusChangeRequestDto requestDto) {
        if (requestDto == null && status != null) {
            requestDto = EventStatusChangeRequestDto.builder().targetStatus(status).build();
        }
        if (requestDto == null || requestDto.getTargetStatus() == null) {
            throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, "UNKNOWN", "null");
        }
        return eventService.updateEventStatus(id, requestDto);
    }

    /**
     * DELETE /api/v1/events/{id} → Etkinliği mantıksal (soft-delete) olarak siler.
     * Yalnızca ADMIN veya etkinliğin sahibi organizatör silebilir.
     *
     * @param id silinecek etkinlik UUID
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN') or @securityService.isEventOrganizer(#id)")
    public void deleteEvent(@PathVariable UUID id) {
        eventService.deleteEvent(id);
    }

    /**
     * PATCH /api/v1/events/{id}/verify → Etkinliği onaylar (is_verified = true).
     * Yalnızca sistem yöneticileri (ADMIN) erişebilir.
     *
     * <p><b>Güvenlik & Rol:</b>
     * - {@code @PreAuthorize("hasRole('ADMIN')")}: Etkinliğin sahibi organizatör dahi
     *   kendi etkinliğini onaylayamaz; resmi doğrulama yalnızca Admin tekelindedir.
     *
     * @param id doğrulanacak etkinlik UUID
     * @return doğrulanmış etkinlik yanıt DTO'su
     */
    @PatchMapping("/{id}/verify")
    @PreAuthorize("hasRole('ADMIN')")
    public EventResponseDto verifyEvent(@PathVariable UUID id) {
        return eventService.verifyEvent(id);
    }

    /**
     * PUT /api/v1/events/{id} → Etkinlik bilgilerini günceller.
     * Yalnızca etkinliği oluşturan organizatör veya sistem yöneticisi (ADMIN) güncelleyebilir.
     *
     * @param id         güncellenecek etkinlik UUID
     * @param requestDto güncellenecek etkinlik bilgileri
     * @return güncellenmiş etkinlik yanıt DTO'su
     */
    @PutMapping("/{id}")
    @PreAuthorize("@securityService.isEventOrganizer(#id)")
    public EventResponseDto updateEvent(
            @PathVariable UUID id,
            @Valid @RequestBody EventUpdateRequestDto requestDto) {
        return eventService.updateEvent(id, requestDto);
    }
}
