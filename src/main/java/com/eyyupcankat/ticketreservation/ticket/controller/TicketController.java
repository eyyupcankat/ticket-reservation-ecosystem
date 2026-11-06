package com.eyyupcankat.ticketreservation.ticket.controller;

import com.eyyupcankat.ticketreservation.common.response.PageResponse;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.service.TicketService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Ticket domain REST API uç noktaları.
 *
 * <p>Güvenlik Notları:
 * - Purchase price client'tan ALINMAZ (Price Tampering koruması).
 *   DTO'da fiyat alanı yoktur; sunucu koltuğun DB fiyatını kullanır.
 * - İleride @Idempotent AOP anotasyonu ile çift tıklama koruması eklenecek (Aşama 5.4).
 * - Aşama 3'te @PreAuthorize ile RBAC koruması eklenecek.
 */
@RestController
@RequestMapping("/api/v1/tickets")
@RequiredArgsConstructor
public class TicketController {

    private final TicketService ticketService;

    /**
     * POST /api/v1/tickets/purchase → Bilet satın alma.
     *
     * <p>İş akışı (servis katmanında):
     * 1. Kullanıcı kontrolü
     * 2. Koltuk kontrolü + müsaitlik
     * 3. Etkinlik kontrolü
     * 4. Koltuğu SOLD yap
     * 5. Ticket entity oluştur
     *
     * <p>@ResponseStatus(CREATED): Başarılı satın alma 201 döner.
     */
    @PostMapping("/purchase")
    @ResponseStatus(HttpStatus.CREATED)
    public TicketResponseDto purchaseTicket(@Valid @RequestBody TicketPurchaseRequestDto requestDto) {
        return ticketService.purchaseTicket(requestDto);
    }

    /**
     * GET /api/v1/tickets/{id} → Bilet detayı sorgulama.
     */
    @GetMapping("/{id}")
    public TicketResponseDto getTicketById(@PathVariable UUID id) {
        return ticketService.getTicketById(id);
    }

    /**
     * GET /api/v1/tickets/by-user/{userId}?page=0&size=10 → Kullanıcı biletleri.
     *
     * <p>Kullanım: "Biletlerim" ekranı. Sayfalı dönüş ile
     * çok biletli kullanıcılarda performans korunur.
     */
    @GetMapping("/by-user/{userId}")
    public PageResponse<TicketResponseDto> getTicketsByUserId(
            @PathVariable UUID userId, Pageable pageable) {
        return PageResponse.of(ticketService.getTicketsByUserId(userId, pageable));
    }

    /**
     * GET /api/v1/tickets/by-event/{eventId}?page=0&size=10 → Etkinlik biletleri.
     *
     * <p>Kullanım: Organizatörün satış takip paneli.
     */
    @GetMapping("/by-event/{eventId}")
    public PageResponse<TicketResponseDto> getTicketsByEventId(
            @PathVariable UUID eventId, Pageable pageable) {
        return PageResponse.of(ticketService.getTicketsByEventId(eventId, pageable));
    }

    /**
     * POST /api/v1/tickets/{id}/refund → İade talebi başlat.
     *
     * <p>İş Kuralı: Yalnızca COMPLETED biletler iade alabilir.
     * Statü REFUND_PENDING'e geçer; asenkron ödeme iadesi Aşama 6'da.
     *
     * <p>POST (PUT/PATCH değil): İade yeni bir işlem/süreç başlatır,
     * mevcut kaynağı düzenlemez → POST semantiği uygundur.
     */
    @PostMapping("/{id}/refund")
    public TicketResponseDto initiateRefund(@PathVariable UUID id) {
        return ticketService.initiateRefund(id);
    }
}

