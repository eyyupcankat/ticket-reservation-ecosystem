package com.eyyupcankat.ticketreservation.ticket.repository;

import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code uk_tickets_active_seat} PostgreSQL kısmi benzersiz indeksinin
 * ({@code WHERE status IN ('PENDING', 'COMPLETED')}) veritabanı seviyesindeki davranışını
 * doğrulayan JPA dilim (slice) test sınıfıdır.
 *
 * <p><b>Mimari Amaç:</b>
 * Aynı koltuk ({@code seat_id}) üzerinde yalnızca tek bir aktif ({@code PENDING} veya
 * {@code COMPLETED}) bilete izin verilmesini, buna karşın {@code CANCELLED} veya
 * {@code REFUNDED} biletlerden sonra aynı koltuğun yeniden satılabilmesini doğrular.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DisplayName("Ticket Partial Unique Index (uk_tickets_active_seat) Testleri")
class TicketPartialUniqueIndexTest {

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private TicketRepository ticketRepository;

    private User buyer;
    private Event event;
    private Seat seat;

    @BeforeEach
    void setUp() {
        buyer = User.builder()
                .email("partial.buyer." + UUID.randomUUID() + "@test.com")
                .password("securepass")
                .role(Role.USER)
                .isVerified(true)
                .build();
        entityManager.persist(buyer);

        User organizer = User.builder()
                .email("partial.organizer." + UUID.randomUUID() + "@test.com")
                .password("securepass")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .build();
        entityManager.persist(organizer);

        Venue venue = Venue.builder()
                .name("Zorlu PSM")
                .city("Istanbul")
                .address("Besiktas")
                .build();
        entityManager.persist(venue);

        LocalDateTime eventDate = LocalDateTime.now().plusDays(14);
        event = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .name("Partial Index Concert")
                .date(eventDate)
                .endDate(eventDate.plusHours(3))
                .status(EventStatus.PUBLISHED)
                .build();
        entityManager.persist(event);

        seat = Seat.builder()
                .eventId(event.getId())
                .seatCode("VIP-1")
                .price(new BigDecimal("450.00"))
                .status(SeatStatus.AVAILABLE)
                .build();
        entityManager.persist(seat);

        entityManager.flush();
    }

    @Test
    @DisplayName("CANCELLED durumundaki biletin ardından aynı seat_id için yeni PENDING bilet oluşturulabilmelidir")
    void shouldAllowNewPendingTicketAfterCancelledTicketOnSameSeat() {
        // Given
        Ticket cancelledTicket = buildTicket(TicketStatus.CANCELLED);
        entityManager.persistAndFlush(cancelledTicket);

        // When
        Ticket newPendingTicket = buildTicket(TicketStatus.PENDING);
        Ticket saved = entityManager.persistAndFlush(newPendingTicket);

        // Then
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getSeatId()).isEqualTo(seat.getId());
        assertThat(saved.getStatus()).isEqualTo(TicketStatus.PENDING);
    }

    @Test
    @DisplayName("REFUNDED durumundaki biletin ardından aynı seat_id için yeni PENDING bilet oluşturulabilmelidir")
    void shouldAllowNewPendingTicketAfterRefundedTicketOnSameSeat() {
        // Given
        Ticket refundedTicket = buildTicket(TicketStatus.REFUNDED);
        entityManager.persistAndFlush(refundedTicket);

        // When
        Ticket newPendingTicket = buildTicket(TicketStatus.PENDING);
        Ticket saved = entityManager.persistAndFlush(newPendingTicket);

        // Then
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getSeatId()).isEqualTo(seat.getId());
        assertThat(saved.getStatus()).isEqualTo(TicketStatus.PENDING);
    }

    @Test
    @DisplayName("Aynı seat_id üzerinde iki PENDING bilet oluşturulduğunda DataIntegrityViolationException fırlatılmalıdır")
    void shouldFailWhenTwoPendingTicketsExistOnSameSeat() {
        // Given
        Ticket firstPending = buildTicket(TicketStatus.PENDING);
        entityManager.persistAndFlush(firstPending);

        // When & Then
        Ticket secondPending = buildTicket(TicketStatus.PENDING);
        assertThatThrownBy(() -> ticketRepository.saveAndFlush(secondPending))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_tickets_active_seat");
    }

    @Test
    @DisplayName("Aynı seat_id üzerinde COMPLETED bilet varken yeni PENDING bilet oluşturulduğunda DataIntegrityViolationException fırlatılmalıdır")
    void shouldFailWhenCompletedAndPendingTicketsExistOnSameSeat() {
        // Given
        Ticket completedTicket = buildTicket(TicketStatus.COMPLETED);
        entityManager.persistAndFlush(completedTicket);

        // When & Then
        Ticket newPendingTicket = buildTicket(TicketStatus.PENDING);
        assertThatThrownBy(() -> ticketRepository.saveAndFlush(newPendingTicket))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_tickets_active_seat");
    }

    @Test
    @DisplayName("Farklı koltuklarda qrCodeHash null olan birden fazla PENDING bilet V12 kısmi benzersiz indeksi ile izin verilmelidir")
    void shouldAllowMultiplePendingTicketsWithNullQrCodeHashOnDifferentSeats() {
        // Given
        Seat secondSeat = Seat.builder()
                .eventId(event.getId())
                .seatCode("VIP-2")
                .price(new BigDecimal("450.00"))
                .status(SeatStatus.AVAILABLE)
                .build();
        entityManager.persistAndFlush(secondSeat);

        Ticket firstPending = Ticket.builder()
                .userId(buyer.getId())
                .seatId(seat.getId())
                .eventId(event.getId())
                .purchasePrice(new BigDecimal("450.00"))
                .qrCodeHash(null)
                .status(TicketStatus.PENDING)
                .build();

        Ticket secondPending = Ticket.builder()
                .userId(buyer.getId())
                .seatId(secondSeat.getId())
                .eventId(event.getId())
                .purchasePrice(new BigDecimal("450.00"))
                .qrCodeHash(null)
                .status(TicketStatus.PENDING)
                .build();

        // When
        Ticket savedFirst = ticketRepository.saveAndFlush(firstPending);
        Ticket savedSecond = ticketRepository.saveAndFlush(secondPending);

        // Then
        assertThat(savedFirst.getId()).isNotNull();
        assertThat(savedFirst.getQrCodeHash()).isNull();
        assertThat(savedSecond.getId()).isNotNull();
        assertThat(savedSecond.getQrCodeHash()).isNull();
    }

    private Ticket buildTicket(TicketStatus status) {
        return Ticket.builder()
                .userId(buyer.getId())
                .seatId(seat.getId())
                .eventId(event.getId())
                .purchasePrice(new BigDecimal("450.00"))
                .qrCodeHash("QR-" + UUID.randomUUID())
                .paymentTransId("PAY-" + UUID.randomUUID())
                .status(status)
                .build();
    }
}
