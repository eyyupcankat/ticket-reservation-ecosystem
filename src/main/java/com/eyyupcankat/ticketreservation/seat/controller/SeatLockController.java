package com.eyyupcankat.ticketreservation.seat.controller;

import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.service.SeatLockService;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Koltuk geçici kilitleme (Hold Lock) ve kilit açma (Unlock) REST API uç noktaları.
 *
 * <p><b>Mimari Rolü ve Güvenlik (RBAC & Sahiplik):</b>
 * <ul>
 *   <li><b>POST /api/v1/seats/{id}/lock:</b> Kullanıcı salon krokisinden koltuk seçip ödeme adımına
 *       geçtiğinde çağrılır. Oturum açmış tüm kullanıcılar ({@code @PreAuthorize("isAuthenticated()")})
 *       tarafından çalıştırılabilir. İki kademeli kilit motoru devreye girer.</li>
 *   <li><b>POST /api/v1/seats/{id}/unlock:</b> Kullanıcı ödemeden vazgeçtiğinde veya ADMIN müdahalesinde
 *       çağrılır. Yalnızca koltuğu kilitleyen kullanıcı veya ADMIN
 *       ({@code @PreAuthorize("hasRole('ADMIN') or @securityService.isSeatLockOwner(#id)")})
 *       tarafından çalıştırılabilir.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/seats")
@RequiredArgsConstructor
public class SeatLockController {

    private final SeatLockService seatLockService;
    private final SecurityService securityService;

    /**
     * POST /api/v1/seats/{id}/lock → Koltuğu aktif kullanıcı adına 10 dakikalığına kilitler.
     *
     * @param id kilitlenecek koltuğun UUID'si
     * @return kilitlenmiş koltuk detay DTO'su
     */
    @PostMapping("/{id}/lock")
    @PreAuthorize("isAuthenticated()")
    public SeatResponseDto lockSeat(@PathVariable UUID id) {
        User currentUser = securityService.getAuthenticatedUser();
        return seatLockService.lockSeat(id, currentUser.getId());
    }

    /**
     * POST /api/v1/seats/{id}/unlock → Koltuk üzerindeki geçici kilidi kaldırır.
     *
     * @param id kilidi açılacak koltuğun UUID'si
     * @return kilidi açılmış (AVAILABLE) koltuk detay DTO'su
     */
    @PostMapping("/{id}/unlock")
    @PreAuthorize("hasRole('ADMIN') or @securityService.isSeatLockOwner(#id)")
    public SeatResponseDto unlockSeat(@PathVariable UUID id) {
        User currentUser = securityService.getAuthenticatedUser();
        boolean isAdmin = Role.ADMIN.equals(currentUser.getRole());
        return seatLockService.unlockSeat(id, currentUser.getId(), isAdmin);
    }
}
