package com.eyyupcankat.ticketreservation.seat.service;

import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatStatusChangeRequestDto;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

/**
 * Service contract for Seat domain operations.
 *
 * <p>Bu aşamada temel CRUD ve durum sorgulama operasyonları tanımlanır.
 * Concurrency-safe kilit mekanizması (Redisson + State Pattern) Aşama 4-5'te eklenir.
 */
public interface SeatService {

    /**
     * Bir etkinliğe ait tüm koltukları getirir.
     *
     * @param eventId etkinlik UUID
     * @return koltuk DTO listesi
     */
    List<SeatResponseDto> getSeatsByEventId(UUID eventId);

    /**
     * Bir etkinliğe ait koltukları statüye göre sayfalı getirir.
     *
     * @param eventId  etkinlik UUID
     * @param status   filtre statüsü (AVAILABLE, LOCKED, SOLD)
     * @param pageable sayfa bilgisi
     * @return sayfalı SeatResponseDto listesi
     */
    Page<SeatResponseDto> getSeatsByEventIdAndStatus(UUID eventId, SeatStatus status, Pageable pageable);

    /**
     * Etkinlik koltuklarını isteğe bağlı statü filtresiyle sayfalı getirir.
     *
     * @param eventId  etkinlik UUID (opsiyonel)
     * @param status   filtre statüsü (opsiyonel)
     * @param pageable sayfa ve sıralama bilgisi
     * @return sayfalı SeatResponseDto listesi
     */
    Page<SeatResponseDto> getSeats(UUID eventId, SeatStatus status, Pageable pageable);

    /**
     * ID ile koltuk getirir.
     * İş Kuralı: Bulunamazsa SEAT_NOT_FOUND fırlatılır.
     *
     * @param id koltuk UUID
     * @return bulunan koltuğun DTO'su
     */
    SeatResponseDto getSeatById(UUID id);

    /**
     * Bir etkinlikteki müsait koltuk sayısını döner.
     *
     * @param eventId etkinlik UUID
     * @return AVAILABLE statüsündeki koltuk sayısı
     */
    long countAvailableSeats(UUID eventId);

    /**
     * Koltuk statüsünü durum makinesi (State Pattern) kurallarına göre günceller (Organizatör/Admin idari bloke).
     *
     * @param id         koltuk UUID
     * @param requestDto hedef statü bilgisi
     * @return güncellenmiş koltuk DTO'su
     */
    SeatResponseDto updateSeatStatus(UUID id, SeatStatusChangeRequestDto requestDto);
}

