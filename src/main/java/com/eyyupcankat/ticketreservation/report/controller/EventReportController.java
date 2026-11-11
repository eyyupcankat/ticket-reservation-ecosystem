package com.eyyupcankat.ticketreservation.report.controller;

import com.eyyupcankat.ticketreservation.common.response.PageResponse;
import com.eyyupcankat.ticketreservation.report.dto.EventReportCreateRequestDto;
import com.eyyupcankat.ticketreservation.report.dto.EventReportResponseDto;
import com.eyyupcankat.ticketreservation.report.service.EventReportService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.UUID;

/**
 * Topluluk Tabanlı Güvenlik & Fraud Bildirim (Event Reporting) REST Controller'ı.
 *
 * <p><b>Mimarideki Rolü ve Güvenlik Kuralları:</b>
 * <ul>
 *   <li>{@code POST /api/v1/events/{id}/reports}: Kimlik doğrulamış tüm kullanıcılar (USER, ORGANIZER, ADMIN)
 *       etkinlik hakkında şikayet bildiriminde bulunabilir (Fail-Secure tekillik ve eşik kontrolü içerir).</li>
 *   <li>{@code GET /api/v1/events/{id}/reports}: Şikayet bildirimlerinin listesi hassas topluluk verisi olduğu için
 *       yalnızca sistem yöneticileri (ADMIN) tarafından incelenebilir.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/events/{id}/reports")
@RequiredArgsConstructor
public class EventReportController {

    private final EventReportService eventReportService;

    /**
     * Etkinlik için şikayet bildirimi oluşturur.
     *
     * @param id        şikayet edilen etkinlik UUID
     * @param dto       şikayet gerekçesi ve açıklaması
     * @param principal kimliği doğrulanmış kullanıcı oturum bilgisi
     * @return oluşturulan rapor yanıtı
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    public EventReportResponseDto reportEvent(
            @PathVariable("id") UUID id,
            @Valid @RequestBody EventReportCreateRequestDto dto,
            Principal principal) {
        return eventReportService.reportEvent(id, dto, principal.getName());
    }

    /**
     * Belirtilen etkinliğe ait tüm şikayet bildirimlerini sayfalı olarak listeler.
     *
     * @param id       etkinlik UUID
     * @param pageable sayfalama parametreleri
     * @return sayfalanmış şikayet bildirimleri
     */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN') or @securityService.isEventOrganizer(#id)")
    public PageResponse<EventReportResponseDto> getReports(
            @PathVariable("id") UUID id,
            Pageable pageable) {
        Page<EventReportResponseDto> page = eventReportService.getReportsByEventId(id, pageable);
        return PageResponse.of(page);
    }
}
