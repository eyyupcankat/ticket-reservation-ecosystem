package com.eyyupcankat.ticketreservation.report.service;

import com.eyyupcankat.ticketreservation.report.dto.EventReportCreateRequestDto;
import com.eyyupcankat.ticketreservation.report.dto.EventReportResponseDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Topluluk tabanlı güvenlik ve fraud bildirim servisi arayüzü.
 */
public interface EventReportService {

    /**
     * Bir etkinliği şikayet eder ve bekleyen şikayet eşiği kontrolünü tetikler.
     *
     * @param eventId   şikayet edilecek etkinlik UUID
     * @param dto       şikayet gerekçesi ve açıklaması
     * @param userEmail şikayet eden kullanıcının e-posta adresi
     * @return oluşturulan şikayet yanıt DTO'su
     */
    EventReportResponseDto reportEvent(UUID eventId, EventReportCreateRequestDto dto, String userEmail);

    /**
     * Belirtilen etkinliğe ait tüm şikayetleri sayfalı olarak döner (Admin yetkisinde).
     *
     * @param eventId  etkinlik UUID
     * @param pageable sayfalama parametreleri
     * @return sayfalanmış şikayet listesi
     */
    Page<EventReportResponseDto> getReportsByEventId(UUID eventId, Pageable pageable);
}

