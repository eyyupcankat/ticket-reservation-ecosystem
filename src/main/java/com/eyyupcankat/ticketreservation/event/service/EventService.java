package com.eyyupcankat.ticketreservation.event.service;

import com.eyyupcankat.ticketreservation.event.dto.EventCreateRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventFilterRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventResponseDto;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Service contract for Event domain operations.
 *
 * <p>OCP: Yeni etkinlik tipleri (Spor, Konser, Tiyatro) eklendiğinde bu interface
 * değiştirilmez; implementasyon veya strateji genişletilir.
 */
public interface EventService {

    /**
     * Yeni etkinlik oluşturur.
     * İş Kuralı: Etkinlik tarihi geçmişte olamaz (EVENT_DATE_IN_PAST).
     * İş Kuralı: Organizatör kullanıcının sistemde mevcut olması gerekir (USER_NOT_FOUND).
     *
     * @param requestDto etkinlik oluşturma payload'ı
     * @return kaydedilen etkinliğin DTO'su
     */
    EventResponseDto createEvent(EventCreateRequestDto requestDto);

    /**
     * ID ile etkinlik getirir.
     * İş Kuralı: Bulunamazsa EVENT_NOT_FOUND fırlatılır.
     *
     * @param id etkinlik UUID
     * @return bulunan etkinliğin DTO'su
     */
    EventResponseDto getEventById(UUID id);

    /**
     * Tüm etkinlikleri sayfalı getirir.
     *
     * @param pageable sayfa bilgisi
     * @return sayfalı EventResponseDto listesi
     */
    Page<EventResponseDto> getAllEvents(Pageable pageable);

    /**
     * Dinamik filtre kriterlerine göre etkinlikleri sayfalı arar.
     *
     * @param filter   arama ve filtreleme kriterleri DTO'su (null olabilir)
     * @param pageable sayfa bilgisi
     * @return sayfalı EventResponseDto listesi
     */
    Page<EventResponseDto> searchEvents(EventFilterRequestDto filter, Pageable pageable);

    /**
     * Statüye göre etkinlikleri sayfalı getirir.
     *
     * @param status   filtre statüsü (DRAFT, PUBLISHED, CANCELLED)
     * @param pageable sayfa bilgisi
     * @return sayfalı EventResponseDto listesi
     */
    Page<EventResponseDto> getEventsByStatus(EventStatus status, Pageable pageable);

    /**
     * Etkinlik statüsünü günceller.
     * İş Kuralı: CANCELLED etkinlik yeniden aktif edilemez (EVENT_ALREADY_CANCELLED).
     *
     * @param id     etkinlik UUID
     * @param status yeni statü
     * @return güncellenmiş etkinliğin DTO'su
     */
    EventResponseDto updateEventStatus(UUID id, EventStatus status);

    /**
     * Etkinliği soft-delete yapar.
     * İş Kuralı: Bulunamazsa EVENT_NOT_FOUND fırlatılır.
     *
     * @param id silinecek etkinliğin UUID'si
     */
    void deleteEvent(UUID id);
}

