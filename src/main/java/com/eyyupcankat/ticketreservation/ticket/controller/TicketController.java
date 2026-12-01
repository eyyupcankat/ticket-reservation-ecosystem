package com.eyyupcankat.ticketreservation.ticket.controller;

import com.eyyupcankat.ticketreservation.common.idempotency.annotation.Idempotent;
import com.eyyupcankat.ticketreservation.common.response.PageResponse;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketFilterRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.service.TicketService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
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
 * <p>
 * <b>Güvenlik & Mimari Notlar (RBAC & Sahiplik):</b>
 * <ul>
 * <li><b>Price Tampering Koruması:</b> Purchase price client payload'ından ASLA
 * alınmaz; koltuğun veritabanındaki fiyatı baz alınır.</li>
 * <li><b>Satın Alma Ucu:</b> {@code POST /api/v1/tickets}
 * yalnızca {@code USER} veya {@code ADMIN} rolleri tarafından çağrılabilir
 * ({@code @PreAuthorize("hasAnyRole('USER', 'ADMIN')")}).</li>
 * <li><b>Bilet Listeleme:</b> {@code GET /api/v1/tickets} oturum açmış
 * kullanıcılar ({@code @PreAuthorize("isAuthenticated()")}) içindir.
 * Parametresiz çağrıda normal kullanıcı kendi biletlerini, Admin tüm biletleri
 * görür.
 * Belirli kullanıcı veya etkinlik sorgulandığında servis katmanında sahiplik
 * (IDOR) denetlenir.</li>
 * <li><b>Bilet Detayı & İade:</b> {@code GET /api/v1/tickets/{id}} ve
 * {@code POST /api/v1/tickets/{id}/refund}
 * yalnızca {@code ADMIN} veya biletin asıl sahibi
 * ({@code @securityService.isTicketOwner(#id)}) tarafından
 * çalıştırılabilir.</li>
 * <li><b>REST Normalizasyonu:</b> {@code /by-user/...} ve {@code /by-event/...}
 * URI anti-pattern'leri kaldırılmıştır.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/tickets")
@RequiredArgsConstructor()
public class TicketController {

    private final TicketService ticketService;

    /**
     * POST /api/v1/tickets → Bilet satın alma.
     * Yalnızca USER veya ADMIN rolündeki kullanıcılar bilet satın alabilir.
     *
     * @param requestDto satın alma payload'ı
     * @return oluşturulan bilet detay DTO'su
     */
    @PostMapping
    @Idempotent
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    public TicketResponseDto purchaseTicket(@Valid @RequestBody TicketPurchaseRequestDto requestDto) {
        return ticketService.purchaseTicket(requestDto);
    }

    /**
     * GET /api/v1/tickets?userId=...&eventId=...&status=...&page=0&size=10
     * Biletleri dinamik Criteria API ile sayfalı listeler. Giriş yapmış kullanıcılar erişebilir.
     *
     * @param filter   filtreleme kriterleri
     * @param pageable sayfa parametreleri
     * @return sayfalanmış bilet listesi
     */
    @GetMapping
    @PreAuthorize("isAuthenticated()")

    public PageResponse<TicketResponseDto> searchTickets(
            @ModelAttribute TicketFilterRequestDto filter,
            Pageable pageable) {
        return PageResponse.of(ticketService.searchTickets(filter, pageable));
    }

    /**
     * GET /api/v1/tickets/{id} → Bilet detayı sorgulama.
     * Yalnızca ADMIN veya biletin sahibi erişebilir.
     *
     * @param id bilet UUID
     * @return bilet detay DTO'su
     */
    @GetMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN') or @securityService.isTicketOwner(#id)")
    public TicketResponseDto getTicketById(@PathVariable UUID id) {
        return ticketService.getTicketById(id);
    }

    /**
     * POST /api/v1/tickets/{id}/refund → İade talebi başlatma.
     * Yalnızca ADMIN veya biletin sahibi başlatabilir.
     *
     * @param id iade edilecek bilet UUID
     * @return güncellenmiş bilet DTO'su (REFUND_PENDING)
     */
    @PostMapping("/{id}/refund")
    @Idempotent
    @PreAuthorize("hasRole('ADMIN') or @securityService.isTicketOwner(#id)")
    public TicketResponseDto initiateRefund(@PathVariable UUID id) {
        return ticketService.initiateRefund(id);
    }
}
