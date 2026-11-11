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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

/**
 * {@link SecurityService} birim testleri (Unit Tests).
 *
 * <p>Test Kapsamı:
 * <ul>
 *   <li>Aktif kullanıcı çözümleme (Authentication parsing)</li>
 *   <li>Fail-Secure doğrulamaları (Anonymous, boş bağlam, rol eksikliği)</li>
 *   <li>Admin süper kullanıcı ayrıcalığı (Admin bypass)</li>
 *   <li>Hesap sahipliği (isAccountOwner)</li>
 *   <li>Mekan sahipliği (isVenueOwner)</li>
 *   <li>Etkinlik organizatörlüğü (isEventOrganizer)</li>
 *   <li>Bilet sahipliği (isTicketOwner)</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("SecurityService Unit Tests")
class SecurityServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private VenueRepository venueRepository;

    @Mock
    private EventRepository eventRepository;

    @Mock
    private TicketRepository ticketRepository;

    @Mock
    private SeatRepository seatRepository;

    @InjectMocks
    private SecurityService securityService;

    private UUID userId;
    private UUID otherUserId;
    private String userEmail;
    private User normalUser;
    private User adminUser;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        otherUserId = UUID.randomUUID();
        userEmail = "user@example.com";

        normalUser = User.builder()
                .email(userEmail)
                .password("hash123")
                .role(Role.USER)
                .isVerified(true)
                .build();
        normalUser.setId(userId);

        adminUser = User.builder()
                .email("admin@example.com")
                .password("hash123")
                .role(Role.ADMIN)
                .isVerified(true)
                .build();
        adminUser.setId(UUID.randomUUID());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void setSecurityContext(String email, Role role) {
        SimpleGrantedAuthority authority = new SimpleGrantedAuthority("ROLE_" + role.name());
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                email, null, Collections.singletonList(authority));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }

    // ─── 1. getAuthenticatedUser: Başarılı Oturum ───────────────────────────────

    @Test
    @DisplayName("getAuthenticatedUser: Geçerli oturumda aktif kullanıcıyı döner")
    void getAuthenticatedUser_WhenAuthenticated_ShouldReturnUser() {
        setSecurityContext(userEmail, Role.USER);
        given(userRepository.findByEmailIgnoreCase(userEmail)).willReturn(Optional.of(normalUser));

        User result = securityService.getAuthenticatedUser();

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo(userId);
        assertThat(result.getEmail()).isEqualTo(userEmail);
        assertThat(result.getRole()).isEqualTo(Role.USER);
    }

    // ─── 2. getAuthenticatedUser: Boş SecurityContext (UNAUTHORIZED) ────────────

    @Test
    @DisplayName("getAuthenticatedUser: SecurityContext boşsa fail-secure UNAUTHORIZED fırlatır")
    void getAuthenticatedUser_WhenContextEmpty_ShouldThrowUnauthorized() {
        SecurityContextHolder.clearContext();

        assertThatThrownBy(() -> securityService.getAuthenticatedUser())
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType()).isEqualTo(MessageType.UNAUTHORIZED));
    }

    // ─── 3. getAuthenticatedUser: Anonim Oturum (UNAUTHORIZED) ──────────────────

    @Test
    @DisplayName("getAuthenticatedUser: Anonymous token varsa fail-secure UNAUTHORIZED fırlatır")
    void getAuthenticatedUser_WhenAnonymous_ShouldThrowUnauthorized() {
        AnonymousAuthenticationToken anonymousToken = new AnonymousAuthenticationToken(
                "key", "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(anonymousToken);
        SecurityContextHolder.setContext(context);

        assertThatThrownBy(() -> securityService.getAuthenticatedUser())
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType()).isEqualTo(MessageType.UNAUTHORIZED));
    }

    // ─── 4. getAuthenticatedUser: Role Eksikliği (Fail-Secure) ──────────────────

    @Test
    @DisplayName("getAuthenticatedUser: Kullanıcının rolü null ise fail-secure AUTHENTICATION_ROLE_NOT_FOUND fırlatır")
    void getAuthenticatedUser_WhenUserRoleNull_ShouldThrowFailSecureRoleNotFound() {
        setSecurityContext(userEmail, Role.USER);
        User noRoleUser = User.builder()
                .email(userEmail)
                .role(null)
                .build();
        noRoleUser.setId(userId);

        given(userRepository.findByEmailIgnoreCase(userEmail)).willReturn(Optional.of(noRoleUser));

        assertThatThrownBy(() -> securityService.getAuthenticatedUser())
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType()).isEqualTo(MessageType.AUTHENTICATION_ROLE_NOT_FOUND));
    }

    // ─── 5. isAccountOwner Testleri ─────────────────────────────────────────────

    @Test
    @DisplayName("isAccountOwner: Kendi hesabı için true, başkası için false, Admin için her zaman true döner")
    void isAccountOwner_Scenarios() {
        // 1. Kendi hesabı
        setSecurityContext(userEmail, Role.USER);
        given(userRepository.findByEmailIgnoreCase(userEmail)).willReturn(Optional.of(normalUser));
        assertThat(securityService.isAccountOwner(userId)).isTrue();

        // 2. Başkasının hesabı
        assertThat(securityService.isAccountOwner(otherUserId)).isFalse();

        // 3. Null id kontrolü (Fail-Secure)
        assertThatThrownBy(() -> securityService.isAccountOwner(null))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType()).isEqualTo(MessageType.DATA_INTEGRITY_VIOLATION));

        // 4. Admin kullanıcısı (Bypass / Superuser)
        setSecurityContext("admin@example.com", Role.ADMIN);
        given(userRepository.findByEmailIgnoreCase("admin@example.com")).willReturn(Optional.of(adminUser));
        assertThat(securityService.isAccountOwner(otherUserId)).isTrue();
    }

    // ─── 6. isVenueOwner Testleri ───────────────────────────────────────────────

    @Test
    @DisplayName("isVenueOwner: Mekanı oluşturan (createdBy) veya Admin ise true, değilse false döner")
    void isVenueOwner_Scenarios() {
        UUID venueId = UUID.randomUUID();
        Venue ownedVenue = new Venue();
        ownedVenue.setId(venueId);
        ownedVenue.setCreatedBy(userEmail);

        Venue otherVenue = new Venue();
        otherVenue.setId(venueId);
        otherVenue.setCreatedBy("other@example.com");

        setSecurityContext(userEmail, Role.USER);
        given(userRepository.findByEmailIgnoreCase(userEmail)).willReturn(Optional.of(normalUser));

        // Mekan sahibi çağrısı
        given(venueRepository.findById(venueId)).willReturn(Optional.of(ownedVenue));
        assertThat(securityService.isVenueOwner(venueId)).isTrue();

        // Başkasının mekanı çağrısı
        given(venueRepository.findById(venueId)).willReturn(Optional.of(otherVenue));
        assertThat(securityService.isVenueOwner(venueId)).isFalse();

        // Null id kontrolü (Fail-Secure)
        assertThatThrownBy(() -> securityService.isVenueOwner(null))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType()).isEqualTo(MessageType.DATA_INTEGRITY_VIOLATION));

        // Mekan bulunamazsa VENUE_NOT_FOUND
        UUID nonExistingId = UUID.randomUUID();
        given(venueRepository.findById(nonExistingId)).willReturn(Optional.empty());
        assertThatThrownBy(() -> securityService.isVenueOwner(nonExistingId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType()).isEqualTo(MessageType.VENUE_NOT_FOUND));

        // Admin her mekana erişebilir
        setSecurityContext("admin@example.com", Role.ADMIN);
        given(userRepository.findByEmailIgnoreCase("admin@example.com")).willReturn(Optional.of(adminUser));
        assertThat(securityService.isVenueOwner(venueId)).isTrue();
    }

    // ─── 7. isEventOrganizer Testleri ───────────────────────────────────────────

    @Test
    @DisplayName("isEventOrganizer: Etkinliğin sahibi (userId) veya Admin ise true, değilse false döner")
    void isEventOrganizer_Scenarios() {
        UUID eventId = UUID.randomUUID();
        Event ownedEvent = Event.builder()
                .userId(userId)
                .name("Rock Fest")
                .build();
        ownedEvent.setId(eventId);

        Event otherEvent = Event.builder()
                .userId(otherUserId)
                .name("Jazz Night")
                .build();
        otherEvent.setId(eventId);

        setSecurityContext(userEmail, Role.ORGANIZER);
        given(userRepository.findByEmailIgnoreCase(userEmail)).willReturn(Optional.of(normalUser));

        // Organizatör kendi etkinliği
        given(eventRepository.findById(eventId)).willReturn(Optional.of(ownedEvent));
        assertThat(securityService.isEventOrganizer(eventId)).isTrue();

        // Başka organizatörün etkinliği
        given(eventRepository.findById(eventId)).willReturn(Optional.of(otherEvent));
        assertThat(securityService.isEventOrganizer(eventId)).isFalse();

        // Null eventId kontrolü (Fail-Secure)
        assertThatThrownBy(() -> securityService.isEventOrganizer(null))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType()).isEqualTo(MessageType.DATA_INTEGRITY_VIOLATION));

        // Etkinlik bulunamazsa EVENT_NOT_FOUND
        UUID notFoundId = UUID.randomUUID();
        given(eventRepository.findById(notFoundId)).willReturn(Optional.empty());
        assertThatThrownBy(() -> securityService.isEventOrganizer(notFoundId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType()).isEqualTo(MessageType.EVENT_NOT_FOUND));

        // Admin her etkinliğe erişebilir
        setSecurityContext("admin@example.com", Role.ADMIN);
        given(userRepository.findByEmailIgnoreCase("admin@example.com")).willReturn(Optional.of(adminUser));
        assertThat(securityService.isEventOrganizer(eventId)).isTrue();
    }

    // ─── 8. isTicketOwner Testleri ──────────────────────────────────────────────

    @Test
    @DisplayName("isTicketOwner: Biletin sahibi (userId) veya Admin ise true, değilse false döner")
    void isTicketOwner_Scenarios() {
        UUID ticketId = UUID.randomUUID();
        Ticket ownedTicket = Ticket.builder()
                .userId(userId)
                .build();
        ownedTicket.setId(ticketId);

        Ticket otherTicket = Ticket.builder()
                .userId(otherUserId)
                .build();
        otherTicket.setId(ticketId);

        setSecurityContext(userEmail, Role.USER);
        given(userRepository.findByEmailIgnoreCase(userEmail)).willReturn(Optional.of(normalUser));

        // Bilet sahibi çağrısı
        given(ticketRepository.findById(ticketId)).willReturn(Optional.of(ownedTicket));
        assertThat(securityService.isTicketOwner(ticketId)).isTrue();

        // Başkasının bileti çağrısı
        given(ticketRepository.findById(ticketId)).willReturn(Optional.of(otherTicket));
        assertThat(securityService.isTicketOwner(ticketId)).isFalse();

        // Null ticketId kontrolü (Fail-Secure)
        assertThatThrownBy(() -> securityService.isTicketOwner(null))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType()).isEqualTo(MessageType.DATA_INTEGRITY_VIOLATION));

        // Bilet bulunamazsa TICKET_NOT_FOUND
        UUID notFoundTicketId = UUID.randomUUID();
        given(ticketRepository.findById(notFoundTicketId)).willReturn(Optional.empty());
        assertThatThrownBy(() -> securityService.isTicketOwner(notFoundTicketId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType()).isEqualTo(MessageType.TICKET_NOT_FOUND));

        // Admin her bilete erişebilir
        setSecurityContext("admin@example.com", Role.ADMIN);
        given(userRepository.findByEmailIgnoreCase("admin@example.com")).willReturn(Optional.of(adminUser));
        assertThat(securityService.isTicketOwner(ticketId)).isTrue();
    }

    @Test
    @DisplayName("isSeatEventOrganizer: Koltuk etkinlik organizatörlüğü ve fail-secure denetimleri")
    void isSeatEventOrganizer_ShouldVerifyOwnershipCorrectly() {
        UUID seatId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();

        Seat seat = Seat.builder()
                .eventId(eventId)
                .seatCode("A-1")
                .build();
        seat.setId(seatId);

        Event ownedEvent = Event.builder()
                .userId(userId)
                .name("Rock Fest")
                .build();
        ownedEvent.setId(eventId);

        Event otherEvent = Event.builder()
                .userId(otherUserId)
                .name("Pop Fest")
                .build();
        otherEvent.setId(eventId);

        setSecurityContext(userEmail, Role.ORGANIZER);
        given(userRepository.findByEmailIgnoreCase(userEmail)).willReturn(Optional.of(normalUser));

        // Sahip olunan etkinliğin koltuğu
        given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(ownedEvent));
        assertThat(securityService.isSeatEventOrganizer(seatId)).isTrue();

        // Başkasının etkinliğinin koltuğu
        given(eventRepository.findById(eventId)).willReturn(Optional.of(otherEvent));
        assertThat(securityService.isSeatEventOrganizer(seatId)).isFalse();

        // Null seatId kontrolü (Fail-Secure)
        assertThatThrownBy(() -> securityService.isSeatEventOrganizer(null))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType()).isEqualTo(MessageType.DATA_INTEGRITY_VIOLATION));

        // Koltuk bulunamazsa SEAT_NOT_FOUND
        UUID notFoundSeatId = UUID.randomUUID();
        given(seatRepository.findById(notFoundSeatId)).willReturn(Optional.empty());
        assertThatThrownBy(() -> securityService.isSeatEventOrganizer(notFoundSeatId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType()).isEqualTo(MessageType.SEAT_NOT_FOUND));

        // Admin her koltuğa erişebilir
        setSecurityContext("admin@example.com", Role.ADMIN);
        given(userRepository.findByEmailIgnoreCase("admin@example.com")).willReturn(Optional.of(adminUser));
        assertThat(securityService.isSeatEventOrganizer(seatId)).isTrue();
    }
}

