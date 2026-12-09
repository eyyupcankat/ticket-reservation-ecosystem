package com.eyyupcankat.ticketreservation.common.security.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Spring Expression Language (SpEL) tabanlı metot düzeyi yetkilendirme (RBAC) ve
 * veri sahipliği (Data Ownership) denetim servisi.
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * <ul>
 *   <li>Klasik rol kontrolleri (örneğin {@code @PreAuthorize("hasRole('ORGANIZER')")}) yalnızca
 *       kullanıcının genel rolünü sorgular. Ancak sistemde bir organizatörün başka bir organizatörün
 *       etkinliğini düzenlemesi veya bir son kullanıcının başka birinin biletini görüntülemesi/iptal etmesi
 *       engellenmelidir (Data Ownership / IDOR koruması).</li>
 *   <li>Bu servis, Spring Security'nin SpEL ifadesi üzerinden Controller anotasyonlarında
 *       ({@code @PreAuthorize("hasRole('ADMIN') or @securityService.isTicketOwner(#id)")})
 *       çalıştırılarak kaynak bazlı dinamik yetki denetimi sağlar.</li>
 *   <li><b>Fail-Secure & AGENTS.md Uyumu:</b> Kimlik doğrulanmamışsa, anonim oturum söz konusuysa
 *       veya kullanıcının rolü veritabanında eksikse kesinlikle fallback rol atanmaz; anında fail-secure
 *       olarak {@link MessageType#UNAUTHORIZED} veya {@link MessageType#AUTHENTICATION_ROLE_NOT_FOUND}
 *       fırlatılır.</li>
 *   <li><b>Admin Üstünlüğü:</b> {@link Role#ADMIN} rolüne sahip kullanıcılar sistem yöneticisi statüsünde
 *       olduğundan tüm sahiplik denetimlerinden doğrudan onay alarak (bypass / superuser) geçer.</li>
 * </ul>
 */
@Slf4j
@Service("securityService")
@RequiredArgsConstructor
public class SecurityService {

    private final UserRepository userRepository;
    private final VenueRepository venueRepository;
    private final EventRepository eventRepository;
    private final TicketRepository ticketRepository;
    private final SeatRepository seatRepository;

    /**
     * Güvenlik bağlamından ({@link SecurityContextHolder}) o anki kimliği doğrulanmış aktif kullanıcıyı getirir.
     *
     * <p><b>İşleyiş ve Hata Durumları:</b>
     * <ul>
     *   <li>Authentication nesnesi {@code null}, kimliği doğrulanmamış ({@code !isAuthenticated()})
     *       veya {@link AnonymousAuthenticationToken} tipindeyse {@link MessageType#UNAUTHORIZED} fırlatılır.</li>
     *   <li>Kullanıcı veritabanında bulunamazsa {@link MessageType#USER_NOT_FOUND} fırlatılır.</li>
     *   <li>Kullanıcının veritabanında rolü atanmamışsa güvenlik ihlali sayılarak
     *       {@link MessageType#AUTHENTICATION_ROLE_NOT_FOUND} fırlatılır (Fail-Secure).</li>
     * </ul>
     *
     * @return veritabanından sorgulanan güncel {@link User} nesnesi
     * @throws BaseException UNAUTHORIZED, USER_NOT_FOUND veya AUTHENTICATION_ROLE_NOT_FOUND
     */
    @Transactional(readOnly = true)
    public User getAuthenticatedUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken
                || "anonymousUser".equalsIgnoreCase(authentication.getName())) {
            log.warn("Access rejected: No authenticated principal found in SecurityContext");
            throw new BaseException(MessageType.UNAUTHORIZED);
        }

        String email = authentication.getName();
        User currentUser = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> {
                    log.error("Authenticated user [{}] not found in database", email);
                    return new BaseException(MessageType.USER_NOT_FOUND, "email", email);
                });

        if (currentUser.getRole() == null) {
            log.error("Fail-Secure violation: Authenticated user [{}] has no role assigned", email);
            throw new BaseException(MessageType.AUTHENTICATION_ROLE_NOT_FOUND);
        }

        if (currentUser.isSuspended()) {
            log.warn("Security check rejected: User [{}] is suspended", email);
            throw new BaseException(MessageType.ACCOUNT_SUSPENDED);
        }

        return currentUser;
    }

    /**
     * Aktif kullanıcının verilen hesap ID'sinin (User ID) sahibi veya ADMIN olup olmadığını denetler.
     *
     * @param userId denetlenecek hedef kullanıcının UUID'si
     * @return aktif kullanıcı verilen hesabın sahibiyse veya ADMIN ise {@code true}, aksi halde {@code false}
     */
    @Transactional(readOnly = true)
    public boolean isAccountOwner(UUID userId) {
        if (userId == null) {
            throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION, "Target user ID for authorization check cannot be null");
        }

        User currentUser = getAuthenticatedUser();
        if (Role.ADMIN.equals(currentUser.getRole())) {
            return true;
        }

        return currentUser.getId().equals(userId);
    }

    /**
     * Aktif kullanıcının verilen mekanın oluşturanı (createdBy == email) veya ADMIN olup olmadığını denetler.
     *
     * @param venueId denetlenecek mekanın UUID'si
     * @return aktif kullanıcı mekanın oluşturanıysa veya ADMIN ise {@code true}, aksi halde {@code false}
     * @throws BaseException mekan veritabanında bulunamazsa {@link MessageType#VENUE_NOT_FOUND}
     */
    @Transactional(readOnly = true)
    public boolean isVenueOwner(UUID venueId) {
        if (venueId == null) {
            throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION, "Target venue ID for authorization check cannot be null");
        }

        User currentUser = getAuthenticatedUser();
        if (Role.ADMIN.equals(currentUser.getRole())) {
            return true;
        }

        Venue venue = venueRepository.findById(venueId)
                .orElseThrow(() -> new BaseException(MessageType.VENUE_NOT_FOUND, "id", venueId.toString()));

        return venue.getCreatedBy() != null && venue.getCreatedBy().equalsIgnoreCase(currentUser.getEmail());
    }

    /**
     * Aktif kullanıcının verilen etkinliğin sahibi (event.userId == currentUser.id) veya ADMIN olup olmadığını denetler.
     *
     * @param eventId denetlenecek etkinliğin UUID'si
     * @return aktif kullanıcı etkinliği oluşturan organizatörse veya ADMIN ise {@code true}, aksi halde {@code false}
     * @throws BaseException etkinlik veritabanında bulunamazsa {@link MessageType#EVENT_NOT_FOUND}
     */
    @Transactional(readOnly = true)
    public boolean isEventOrganizer(UUID eventId) {
        if (eventId == null) {
            throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION, "Target event ID for authorization check cannot be null");
        }

        User currentUser = getAuthenticatedUser();
        if (Role.ADMIN.equals(currentUser.getRole())) {
            return true;
        }

        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", eventId.toString()));

        return event.getUserId() != null && event.getUserId().equals(currentUser.getId());
    }

    /**
     * Aktif kullanıcının verilen biletin sahibi (ticket.userId == currentUser.id) veya ADMIN olup olmadığını denetler.
     *
     * @param ticketId denetlenecek biletin UUID'si
     * @return aktif kullanıcı biletin sahibiyse veya ADMIN ise {@code true}, aksi halde {@code false}
     * @throws BaseException bilet veritabanında bulunamazsa {@link MessageType#TICKET_NOT_FOUND}
     */
    @Transactional(readOnly = true)
    public boolean isTicketOwner(UUID ticketId) {
        if (ticketId == null) {
            throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION, "Target ticket ID for authorization check cannot be null");
        }

        User currentUser = getAuthenticatedUser();
        if (Role.ADMIN.equals(currentUser.getRole())) {
            return true;
        }

        Ticket ticket = ticketRepository.findById(ticketId)
                .orElseThrow(() -> new BaseException(MessageType.TICKET_NOT_FOUND, "id", ticketId.toString()));

        return ticket.getUserId() != null && ticket.getUserId().equals(currentUser.getId());
    }

    /**
     * Aktif kullanıcının verilen koltuğun ait olduğu etkinliğin organizatörü veya ADMIN olup olmadığını denetler.
     *
     * @param seatId denetlenecek koltuğun UUID'si
     * @return aktif kullanıcı koltuğun bağlı olduğu etkinliğin organizatörüyse veya ADMIN ise {@code true}, aksi halde {@code false}
     * @throws BaseException koltuk veritabanında bulunamazsa {@link MessageType#SEAT_NOT_FOUND}
     */
    @Transactional(readOnly = true)
    public boolean isSeatEventOrganizer(UUID seatId) {
        if (seatId == null) {
            throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION, "Target seat ID for authorization check cannot be null");
        }

        User currentUser = getAuthenticatedUser();
        if (Role.ADMIN.equals(currentUser.getRole())) {
            return true;
        }

        Seat seat = seatRepository.findById(seatId)
                .orElseThrow(() -> new BaseException(MessageType.SEAT_NOT_FOUND, "id", seatId.toString()));

        return isEventOrganizer(seat.getEventId());
    }

    /**
     * Aktif kullanıcının verilen koltuğun geçici kilit sahibi (lockedBy == currentUser.id) veya ADMIN olup olmadığını denetler.
     *
     * @param seatId denetlenecek koltuğun UUID'si
     * @return aktif kullanıcı koltuğu rezerve eden kişiyse veya ADMIN ise {@code true}, aksi halde {@code false}
     * @throws BaseException koltuk veritabanında bulunamazsa {@link MessageType#SEAT_NOT_FOUND}
     */
    @Transactional(readOnly = true)
    public boolean isSeatLockOwner(UUID seatId) {
        if (seatId == null) {
            throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION, "Target seat ID for authorization check cannot be null");
        }

        User currentUser = getAuthenticatedUser();
        if (Role.ADMIN.equals(currentUser.getRole())) {
            return true;
        }

        Seat seat = seatRepository.findById(seatId)
                .orElseThrow(() -> new BaseException(MessageType.SEAT_NOT_FOUND, "id", seatId.toString()));

        return seat.getLockedBy() != null && seat.getLockedBy().equals(currentUser.getId());
    }
}

