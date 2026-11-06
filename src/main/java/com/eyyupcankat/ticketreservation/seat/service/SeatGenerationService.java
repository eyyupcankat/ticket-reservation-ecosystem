package com.eyyupcankat.ticketreservation.seat.service;

import com.eyyupcankat.ticketreservation.seat.dto.SeatBulkCreateRequestDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatBulkCreateResponseDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatCreateDto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Service contract for high-performance bulk seat generation.
 *
 * <p>Mimarinin Kalbi (Batch Insert & Performance):
 * - 50.000 koltuk JPA entity döngüsü ile tek tek {@code save()} EDİLMEZ.
 *   Çünkü Hibernate First Level Cache şişer, her nesne için dirty checking yapılır ve bellek tükenir.
 * - Bunun yerine {@code JdbcTemplate.batchUpdate()} ile 1.000'lik optimize SQL batch paketleri basılır.
 */
public interface SeatGenerationService {

    /**
     * DTO üzerinden toplu koltuk üretir ve özet yanıt döner.
     *
     * @param requestDto toplu üretim parametreleri (eventId, totalSeats, basePrice, prefix)
     * @return üretim özet raporu DTO
     */
    SeatBulkCreateResponseDto generateSeats(SeatBulkCreateRequestDto requestDto);

    /**
     * Otomatik koltuk kodlarıyla (örn: A-1, A-2, ... A-50000) toplu koltuk üretir.
     *
     * @param eventId    etkinlik UUID'si
     * @param totalSeats üretilecek toplam koltuk adedi (örn: 50.000)
     * @param basePrice  koltuk baz fiyatı
     * @param prefix     koltuk kodu ön eki (örn: "VIP", "CAT1", "A")
     * @return veritabanına eklenen koltuk adedi
     */
    int generateSeats(UUID eventId, int totalSeats, BigDecimal basePrice, String prefix);

    /**
     * Özel koltuk listesiyle optimize batch insert gerçekleştirir.
     *
     * @param eventId etkinlik UUID'si
     * @param seats   eklenecek koltuk verileri
     * @return veritabanına eklenen koltuk adedi
     */
    int generateSeats(UUID eventId, List<SeatCreateDto> seats);
}

