package com.eyyupcankat.ticketreservation.venue.service;

import com.eyyupcankat.ticketreservation.venue.dto.VenueCreateRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueResponseDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueUpdateRequestDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Service contract for Venue domain operations.
 *
 * <p>DIP: Controller'lar bu interface'e bağlanır; implementasyon değiştirildiğinde
 * controller kodu etkilenmez.
 */
public interface VenueService {

    /**
     * Yeni bir mekan kaydeder.
     * İş Kuralı: Aynı isimde (case-insensitive) mekan varsa DATA_INTEGRITY_VIOLATION anlamında
     * hata fırlatır.
     *
     * @param requestDto mekan oluşturma payload'ı
     * @return kaydedilen mekanın DTO'su
     */
    VenueResponseDto createVenue(VenueCreateRequestDto requestDto);

    /**
     * ID ile mekan getirir.
     * İş Kuralı: Bulunamazsa BaseException(VENUE_NOT_FOUND) fırlatılır.
     * Not: MessageType'ta VENUE_NOT_FOUND yoksa DATA_INTEGRITY_VIOLATION kullanılır;
     *      ilerleyen aşamada eklenebilir.
     *
     * @param id mekan UUID
     * @return bulunan mekanın DTO'su
     */
    VenueResponseDto getVenueById(UUID id);

    /**
     * Şehre göre mekanları sayfalı getirir.
     *
     * @param city   filtre şehri
     * @param pageable sayfa bilgisi
     * @return sayfalı VenueResponseDto listesi
     */
    Page<VenueResponseDto> getVenuesByCity(String city, Pageable pageable);

    /**
     * Mekanları isim ve/veya şehir kriterlerine göre dinamik olarak sayfalı listeler.
     *
     * @param name     mekan adı filtresi (opsiyonel)
     * @param city     şehir filtresi (opsiyonel)
     * @param pageable sayfa ve sıralama bilgisi
     * @return sayfalı VenueResponseDto listesi
     */
    Page<VenueResponseDto> getVenues(String name, String city, Pageable pageable);

    /**
     * Tüm aktif mekanları sayfalı getirir.
     *
     * @param pageable sayfa bilgisi
     * @return sayfalı VenueResponseDto listesi
     */
    Page<VenueResponseDto> getAllVenues(Pageable pageable);

    /**
     * Mekanı soft-delete yapar.
     *
     * @param id silinecek mekanın UUID'si
     */
    void deleteVenue(UUID id);

    /**
     * Mekan bilgilerini günceller (isim, şehir, açık adres, kapasite).
     * İş Kuralı: Mekan bulunamazsa VENUE_NOT_FOUND fırlatılır.
     * İş Kuralı: Şehir ve adres güncellenirken çok katmanlı tekillik (uniqueness scoping) denetlenir.
     *
     * @param id         güncellenecek mekan UUID
     * @param requestDto güncellenecek mekan alanları
     * @return güncellenmiş mekan yanıt DTO'su
     */
    VenueResponseDto updateVenue(UUID id, VenueUpdateRequestDto requestDto);
}

