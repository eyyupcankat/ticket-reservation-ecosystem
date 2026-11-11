package com.eyyupcankat.ticketreservation.common.auditing;

import com.eyyupcankat.ticketreservation.common.config.JpaAuditingConfig;
import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * JPA Auditing entegrasyon testi.
 *
 * <p><b>Hedef:</b>
 * Spring Data JPA Auditing ve {@link AuditorAwareImpl} entegrasyonunun
 * {@link User}, {@link Event} ve {@link Ticket} varlıkları üzerinde:
 * <ul>
 *   <li>Oturum açmış kullanıcı varken {@code created_by} ve {@code last_modified_by} alanlarını
 *       oturumdaki e-posta ile otomatik doldurmasını doğrulamak.</li>
 *   <li>Varlık güncellendiğinde {@code last_modified_by} alanının yeni oturum açan kullanıcıyla
 *       güncellenirken {@code created_by} alanının orijinal sahibinde kalmasını (değişmezlik) doğrulamak.</li>
 *   <li>Anonim dış isteklerde "anonymous" atanmasını doğrulamak.</li>
 *   <li>Oturum yokken dahili görevler için "system" yazılmasını doğrulamak.</li>
 *   <li>Bozuk/boşluklu oturumlarda fail-secure BaseException fırlatılmasını doğrulamak.</li>
 * </ul>
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaAuditingConfig.class, AuditorAwareImpl.class})
@DisplayName("JPA Auditing Integration Tests")
class JpaAuditingIntegrationTest {

    @Autowired
    private TestEntityManager entityManager;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(String email, String role) {
        UserDetails userDetails = org.springframework.security.core.userdetails.User.withUsername(email)
                .password("password123")
                .roles(role)
                .build();
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                userDetails, null, userDetails.getAuthorities());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
    }

    @Test
    @DisplayName("Should automatically populate created_by and last_modified_by with user's email for User entity")
    void shouldAuditUserEntity_WhenAuthenticated() {
        // Arrange
        String auditorEmail = "admin.creator@ticket.com";
        authenticateAs(auditorEmail, "ADMIN");

        User user = User.builder()
                .email("new.member@ticket.com")
                .password("encoded_pass")
                .role(Role.USER)
                .isVerified(true)
                .build();

        // Act
        User savedUser = entityManager.persistAndFlush(user);
        entityManager.clear();

        // Assert
        User reloadedUser = entityManager.find(User.class, savedUser.getId());
        assertThat(reloadedUser).isNotNull();
        assertThat(reloadedUser.getCreatedBy()).isEqualTo(auditorEmail);
        assertThat(reloadedUser.getLastModifiedBy()).isEqualTo(auditorEmail);
        assertThat(reloadedUser.getCreatedAt()).isNotNull();
        assertThat(reloadedUser.getUpdatedAt()).isNotNull();
    }

    @Test
    @DisplayName("Should automatically populate created_by and last_modified_by with organizer's email for Event entity")
    void shouldAuditEventEntity_WhenAuthenticated() {
        // Arrange
        String organizerEmail = "rock.organizer@ticket.com";
        authenticateAs(organizerEmail, "ORGANIZER");

        User organizer = User.builder()
                .email("internal.organizer@ticket.com")
                .password("pass")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .build();
        entityManager.persist(organizer);

        Venue venue = Venue.builder()
                .name("Rock Arena")
                .city("Istanbul")
                .address("Kadikoy")
                .build();
        entityManager.persist(venue);

        LocalDateTime start1 = LocalDateTime.now().plusMonths(1);
        Event event = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .name("Rock Fest 2026")
                .date(start1)
                .endDate(start1.plusHours(3))
                .status(EventStatus.PUBLISHED)
                .build();

        // Act
        Event savedEvent = entityManager.persistAndFlush(event);
        entityManager.clear();

        // Assert
        Event reloadedEvent = entityManager.find(Event.class, savedEvent.getId());
        assertThat(reloadedEvent).isNotNull();
        assertThat(reloadedEvent.getCreatedBy()).isEqualTo(organizerEmail);
        assertThat(reloadedEvent.getLastModifiedBy()).isEqualTo(organizerEmail);
    }

    @Test
    @DisplayName("Should automatically populate created_by and last_modified_by with customer's email for Ticket entity")
    void shouldAuditTicketEntity_WhenAuthenticated() {
        // Arrange
        String buyerEmail = "ticket.customer@ticket.com";
        authenticateAs(buyerEmail, "USER");

        User customer = User.builder()
                .email("ticket.buyer.entity@ticket.com")
                .password("pass")
                .role(Role.USER)
                .isVerified(true)
                .build();
        entityManager.persist(customer);

        LocalDateTime start2 = LocalDateTime.now().plusDays(5);
        Event event = Event.builder()
                .userId(customer.getId())
                .name("Concert")
                .date(start2)
                .endDate(start2.plusHours(3))
                .status(EventStatus.PUBLISHED)
                .build();
        entityManager.persist(event);

        Seat seat = Seat.builder()
                .eventId(event.getId())
                .seatCode("SEC-1-A")
                .price(BigDecimal.valueOf(250.00))
                .status(SeatStatus.SOLD)
                .build();
        entityManager.persist(seat);

        Ticket ticket = Ticket.builder()
                .userId(customer.getId())
                .seatId(seat.getId())
                .eventId(event.getId())
                .purchasePrice(BigDecimal.valueOf(250.00))
                .qrCodeHash("HASH-" + UUID.randomUUID())
                .status(TicketStatus.COMPLETED)
                .build();

        // Act
        Ticket savedTicket = entityManager.persistAndFlush(ticket);
        entityManager.clear();

        // Assert
        Ticket reloadedTicket = entityManager.find(Ticket.class, savedTicket.getId());
        assertThat(reloadedTicket).isNotNull();
        assertThat(reloadedTicket.getCreatedBy()).isEqualTo(buyerEmail);
        assertThat(reloadedTicket.getLastModifiedBy()).isEqualTo(buyerEmail);
    }

    @Test
    @DisplayName("Should update last_modified_by while keeping created_by intact when entity is modified by another user")
    void shouldUpdateLastModifiedBy_WhilePreservingCreatedBy() {
        // 1. Arrange: İlk oluşturan kullanıcı kaydı oluşturur
        String creatorEmail = "original.creator@ticket.com";
        authenticateAs(creatorEmail, "USER");

        User user = User.builder()
                .email("mutable.user@ticket.com")
                .password("pass123")
                .role(Role.USER)
                .isVerified(false)
                .build();

        User savedUser = entityManager.persistAndFlush(user);
        entityManager.clear();

        // 2. Act: Farklı bir kullanıcı (Admin) kaydı günceller
        String modifierEmail = "admin.supervisor@ticket.com";
        authenticateAs(modifierEmail, "ADMIN");

        User userToUpdate = entityManager.find(User.class, savedUser.getId());
        userToUpdate.setVerified(true);
        entityManager.persistAndFlush(userToUpdate);
        entityManager.clear();

        // 3. Assert: createdBy ilk oluşturanda kalmalı, lastModifiedBy güncelleyen olmalıdır
        User reloadedUser = entityManager.find(User.class, savedUser.getId());
        assertThat(reloadedUser).isNotNull();
        assertThat(reloadedUser.getCreatedBy()).isEqualTo(creatorEmail);
        assertThat(reloadedUser.getLastModifiedBy()).isEqualTo(modifierEmail);
        assertThat(reloadedUser.isVerified()).isTrue();
    }

    @Test
    @DisplayName("Should populate 'anonymous' for created_by and last_modified_by when request is anonymous")
    void shouldAuditEntityWithAnonymous_WhenAuthenticationIsAnonymous() {
        // Arrange
        AnonymousAuthenticationToken anonymousToken = new AnonymousAuthenticationToken(
                "anonKey", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(anonymousToken);
        SecurityContextHolder.setContext(context);

        User user = User.builder()
                .email("self.registered@ticket.com")
                .password("plain_or_encoded")
                .role(Role.USER)
                .isVerified(false)
                .build();

        // Act
        User savedUser = entityManager.persistAndFlush(user);
        entityManager.clear();

        // Assert
        User reloadedUser = entityManager.find(User.class, savedUser.getId());
        assertThat(reloadedUser).isNotNull();
        assertThat(reloadedUser.getCreatedBy()).isEqualTo(AuditorAwareImpl.ANONYMOUS_AUDITOR);
        assertThat(reloadedUser.getLastModifiedBy()).isEqualTo(AuditorAwareImpl.ANONYMOUS_AUDITOR);
    }

    @Test
    @DisplayName("Should fallback to 'system' for created_by and last_modified_by when context is completely empty")
    void shouldFallbackToSystem_WhenSecurityContextEmpty() {
        // Arrange
        SecurityContextHolder.clearContext();

        User user = User.builder()
                .email("system.seeded@ticket.com")
                .password("seed_pass")
                .role(Role.USER)
                .isVerified(true)
                .build();

        // Act
        User savedUser = entityManager.persistAndFlush(user);
        entityManager.clear();

        // Assert
        User reloadedUser = entityManager.find(User.class, savedUser.getId());
        assertThat(reloadedUser).isNotNull();
        assertThat(reloadedUser.getCreatedBy()).isEqualTo(AuditorAwareImpl.SYSTEM_AUDITOR);
        assertThat(reloadedUser.getLastModifiedBy()).isEqualTo(AuditorAwareImpl.SYSTEM_AUDITOR);
    }

    @Test
    @DisplayName("Should throw BaseException(INVALID_TOKEN) fail-securely when authenticated principal has blank username")
    void shouldThrowBaseException_WhenAuthenticatedPrincipalHasBlankUsername() {
        // Arrange: Bozuk/boş kullanıcı adı içeren kimlik
        Authentication authentication = mock(Authentication.class);
        given(authentication.isAuthenticated()).willReturn(true);
        given(authentication.getName()).willReturn("   ");

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);

        User user = User.builder()
                .email("corrupted.audit@ticket.com")
                .password("pass")
                .role(Role.USER)
                .isVerified(true)
                .build();

        // Act & Assert: JPA persist anında AuditorAware devreye girdiğinde hata fırlatılmalı
        assertThatThrownBy(() -> entityManager.persistAndFlush(user))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> {
                    BaseException baseException = (BaseException) ex;
                    assertThat(baseException.getMessageType()).isEqualTo(MessageType.INVALID_TOKEN);
                });
    }
}
