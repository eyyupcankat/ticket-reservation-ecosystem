package com.eyyupcankat.ticketreservation.seat.controller;

import com.eyyupcankat.ticketreservation.common.response.PageResponse;
import com.eyyupcankat.ticketreservation.seat.dto.SeatBulkCreateRequestDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatBulkCreateResponseDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.service.SeatGenerationService;
import com.eyyupcankat.ticketreservation.seat.service.SeatService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Seat domain REST API uç noktaları.
 *
 * <p>Koltuk oluşturma: {@link SeatGenerationService} (Aşama 2.9 → JdbcTemplate batch insert).
 * Koltuk durum geçişleri: State Pattern + Redisson (Aşama 4-5).
 */
@RestController
@RequestMapping("/api/v1/seats")
@RequiredArgsConstructor
public class SeatController {

    private final SeatService seatService;
    private final SeatGenerationService seatGenerationService;

    /**
     * POST /api/v1/seats/bulk → Bir etkinlik için toplu koltuk üretir (JdbcTemplate.batchUpdate).
     */
    @PostMapping("/bulk")
    @ResponseStatus(HttpStatus.CREATED)
    public SeatBulkCreateResponseDto generateBulkSeats(@Valid @RequestBody SeatBulkCreateRequestDto requestDto) {
        return seatGenerationService.generateSeats(requestDto);
    }

    /**
     * GET /api/v1/seats/{id} → ID ile koltuk sorgulama.
     */
    @GetMapping("/{id}")
    public SeatResponseDto getSeatById(@PathVariable UUID id) {
        return seatService.getSeatById(id);
    }

    /**
     * GET /api/v1/seats/by-event/{eventId} → Etkinliğe ait tüm koltukları listele.
     *
     * <p>Not: 50.000 koltuklu etkinliklerde bu endpoint büyük payload döner.
     * Production'da sayfalı versiyonu tercih edilmeli;
     * bu endpoint salon haritası rendering gibi senaryolar içindir.
     */
    @GetMapping("/by-event/{eventId}")
    public List<SeatResponseDto> getSeatsByEventId(@PathVariable UUID eventId) {
        return seatService.getSeatsByEventId(eventId);
    }

    /**
     * GET /api/v1/seats/by-event/{eventId}/filter?status=AVAILABLE&page=0&size=20
     * → Statüye göre sayfalı koltuk listesi.
     *
     * <p>Kullanım: Kullanıcı "Müsait Koltuklar" sekmesini açtığında
     * yalnızca AVAILABLE olanlar sayfalı olarak döner.
     */
    @GetMapping("/by-event/{eventId}/filter")
    public PageResponse<SeatResponseDto> getSeatsByEventIdAndStatus(
            @PathVariable UUID eventId,
            @RequestParam SeatStatus status,
            Pageable pageable) {
        return PageResponse.of(
                seatService.getSeatsByEventIdAndStatus(eventId, status, pageable)
        );
    }

    /**
     * GET /api/v1/seats/by-event/{eventId}/available-count
     * → Etkinlikteki müsait koltuk sayısını döner.
     *
     * <p>COUNT sorgusu entity yüklemez → Hafif ve hızlı.
     * Frontend'de "120 koltuk kaldı" gibi gösterimler içindir.
     */
    @GetMapping("/by-event/{eventId}/available-count")
    public long countAvailableSeats(@PathVariable UUID eventId) {
        return seatService.countAvailableSeats(eventId);
    }
}

