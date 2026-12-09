package com.eyyupcankat.ticketreservation.event.service;

import com.eyyupcankat.ticketreservation.event.dto.EventCreateRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventFilterRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventResponseDto;
import com.eyyupcankat.ticketreservation.event.dto.EventStatusChangeRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventUpdateRequestDto;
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
     * Etkinlik statüsünü durum makinesi kurallarına (State Pattern) göre günceller.
     *
     * @param id         etkinlik UUID
     * @param requestDto hedef statü ve gerekçe bilgisi
     * @return güncellenmiş etkinliğin DTO'su
     */
    EventResponseDto updateEventStatus(UUID id, EventStatusChangeRequestDto requestDto);

    /**
     * Etkinlik statüsünü günceller (Kolaylık / geriye dönük uyumluluk metodu).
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

    /**
     * Etkinliği sistem yöneticisi olarak onaylar (is_verified = true).
     * İş Kuralı: Etkinlik bulunamazsa EVENT_NOT_FOUND fırlatılır.
     *
     * @param id onaylanacak etkinliğin UUID'si
     * @return güncellenmiş etkinlik yanıt DTO'su
     */
    EventResponseDto verifyEvent(UUID id);

    /**
     * Etkinlik bilgilerini günceller (isim, tarih, dinamik detaylar, mekan).
     * İş Kuralı: Etkinlik bulunamazsa EVENT_NOT_FOUND fırlatılır.
     * İş Kuralı: CANCELLED durumundaki etkinlik güncellenemez (EVENT_ALREADY_CANCELLED).
     * İş Kuralı: Yeni etkinlik tarihi geçmişte olamaz (EVENT_DATE_IN_PAST).
     * İş Kuralı: Belirtilen mekan veritabanında mevcut olmalıdır (VENUE_NOT_FOUND).
     *
     * @param id         güncellenecek etkinlik UUID
     * @param requestDto güncellenecek etkinlik alanları
     * @return güncellenmiş etkinlik yanıt DTO'su
     */
    EventResponseDto updateEvent(UUID id, EventUpdateRequestDto requestDto);

    /**
     * Topluluk/fraud şikayet eşiği aşıldığında etkinliği otomatik olarak askıya alır (Fail-Secure)
     * ve {@code events} önbelleğindeki ilgili kaydı temizler.
     *
     * <p><b>Mimarideki Rolü ve DDD Sınırı:</b>
     * {@code report} modülü etkinlik durumunu doğrudan {@code EventRepository} üzerinden değiştirmek
     * yerine {@link EventService} sözleşmesi üzerinden bu metodu çağırır. Böylece hem DDD modül sınırı
     * korunur hem de {@code @CacheEvict} Spring AOP proxy'si üzerinden devreye girerek {@code events}
     * önbelleğinin transaction commit sonrasında tutarlı biçimde temizlenmesi sağlanır.
     *
     * @param eventId askıya alınacak etkinliğin UUID'si
     * @param reason  otomatik askıya alma gerekçesi
     */
    void suspendEventForFraud(UUID eventId, String reason);
}

