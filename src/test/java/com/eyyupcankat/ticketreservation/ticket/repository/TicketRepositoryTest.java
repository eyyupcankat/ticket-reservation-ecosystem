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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class TicketRepositoryTest {

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private TicketRepository ticketRepository;

    private User buyer;
    private Event event;
    private Seat seat1;
    private Seat seat2;

    @BeforeEach
    void setUp() {
        buyer = User.builder()
                .email("ticket.buyer@test.com")
                .password("securepass")
                .role(Role.USER)
                .isVerified(true)
                .build();
        entityManager.persist(buyer);

        User organizer = User.builder()
                .email("ticket.organizer@test.com")
                .password("securepass")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .build();
        entityManager.persist(organizer);

        Venue venue = Venue.builder()
                .name("Harbiye Stage")
                .city("Istanbul")
                .address("Sisli")
                .build();
        entityManager.persist(venue);

        LocalDateTime eventDate = LocalDateTime.now().plusDays(14);
        event = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .name("Acoustic Sessions")
                .date(eventDate)
                .endDate(eventDate.plusHours(3))
                .status(EventStatus.PUBLISHED)
                .build();
        entityManager.persist(event);

        seat1 = Seat.builder()
                .eventId(event.getId())
                .seatCode("ROW-A-1")
                .price(new BigDecimal("300.00"))
                .status(SeatStatus.SOLD)
                .build();
        entityManager.persist(seat1);

        seat2 = Seat.builder()
                .eventId(event.getId())
                .seatCode("ROW-A-2")
                .price(new BigDecimal("300.00"))
                .status(SeatStatus.SOLD)
                .build();
        entityManager.persist(seat2);

        entityManager.flush();
    }

    @Test
    @DisplayName("Should find tickets by userId with list and pagination")
    void shouldFindByUserId() {
        // Arrange
        Ticket ticket = Ticket.builder()
                .userId(buyer.getId())
                .seatId(seat1.getId())
                .eventId(event.getId())
                .purchasePrice(new BigDecimal("300.00"))
                .qrCodeHash(UUID.randomUUID().toString())
                .paymentTransId("PAY-1001")
                .status(TicketStatus.COMPLETED)
                .build();
        entityManager.persistAndFlush(ticket);
        entityManager.clear();

        // Act
        List<Ticket> userTickets = ticketRepository.findByUserId(buyer.getId());
        Page<Ticket> paginated = ticketRepository.findByUserId(buyer.getId(), PageRequest.of(0, 10));

        // Assert
        assertThat(userTickets).hasSize(1);
        assertThat(userTickets.get(0).getPaymentTransId()).isEqualTo("PAY-1001");
        assertThat(paginated.getContent()).hasSize(1);
    }

    @Test
    @DisplayName("Should find ticket by unique seatId")
    void shouldFindBySeatId() {
        // Arrange
        Ticket ticket = Ticket.builder()
                .userId(buyer.getId())
                .seatId(seat1.getId())
                .eventId(event.getId())
                .purchasePrice(new BigDecimal("300.00"))
                .qrCodeHash("UNIQUE-QR-HASH-123")
                .paymentTransId("PAY-1002")
                .status(TicketStatus.COMPLETED)
                .build();
        entityManager.persistAndFlush(ticket);
        entityManager.clear();

        // Act
        Optional<Ticket> found = ticketRepository.findBySeatId(seat1.getId());

        // Assert
        assertThat(found).isPresent();
        assertThat(found.get().getQrCodeHash()).isEqualTo("UNIQUE-QR-HASH-123");
    }

    @Test
    @DisplayName("Should find ticket by unique qrCodeHash")
    void shouldFindByQrCodeHash() {
        // Arrange
        String hash = "QR-SECURE-ABC-789";
        Ticket ticket = Ticket.builder()
                .userId(buyer.getId())
                .seatId(seat2.getId())
                .eventId(event.getId())
                .purchasePrice(new BigDecimal("300.00"))
                .qrCodeHash(hash)
                .paymentTransId("PAY-1003")
                .status(TicketStatus.COMPLETED)
                .build();
        entityManager.persistAndFlush(ticket);
        entityManager.clear();

        // Act
        Optional<Ticket> found = ticketRepository.findByQrCodeHash(hash);

        // Assert
        assertThat(found).isPresent();
        assertThat(found.get().getSeatId()).isEqualTo(seat2.getId());
    }

    @Test
    @DisplayName("Should check ticket existence by seatId")
    void shouldCheckExistsBySeatId() {
        // Arrange
        Ticket ticket = Ticket.builder()
                .userId(buyer.getId())
                .seatId(seat1.getId())
                .eventId(event.getId())
                .purchasePrice(new BigDecimal("300.00"))
                .qrCodeHash("HASH-EXISTS-TEST")
                .paymentTransId("PAY-1004")
                .status(TicketStatus.COMPLETED)
                .build();
        entityManager.persistAndFlush(ticket);
        entityManager.clear();

        // Act & Assert
        assertThat(ticketRepository.existsBySeatId(seat1.getId())).isTrue();
        assertThat(ticketRepository.existsBySeatId(UUID.randomUUID())).isFalse();
    }

    @Test
    @DisplayName("Should find tickets by userId and eventId paged")
    void shouldFindTicketsByUserIdAndEventIdPaged() {
        // Arrange
        Ticket ticket = Ticket.builder()
                .userId(buyer.getId())
                .seatId(seat1.getId())
                .eventId(event.getId())
                .purchasePrice(new BigDecimal("300.00"))
                .qrCodeHash("HASH-USER-EVENT-TEST")
                .paymentTransId("PAY-1005")
                .status(TicketStatus.COMPLETED)
                .build();
        entityManager.persistAndFlush(ticket);
        entityManager.clear();

        // Act
        Page<Ticket> page = ticketRepository.findByUserIdAndEventId(buyer.getId(), event.getId(), PageRequest.of(0, 10));

        // Assert
        assertThat(page.getTotalElements()).isEqualTo(1);
        assertThat(page.getContent().get(0).getQrCodeHash()).isEqualTo("HASH-USER-EVENT-TEST");
    }
}
