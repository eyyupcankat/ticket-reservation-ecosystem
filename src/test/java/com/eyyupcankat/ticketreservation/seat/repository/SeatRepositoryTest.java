package com.eyyupcankat.ticketreservation.seat.repository;

import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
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

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class SeatRepositoryTest {

        @Autowired
        private TestEntityManager entityManager;

        @Autowired
        private SeatRepository seatRepository;

        private Event testEvent;

        @BeforeEach
        void setUp() {
                User organizer = User.builder()
                                .email("seat.organizer@test.com")
                                .password("secret123")
                                .role(Role.ORGANIZER)
                                .isVerified(true)
                                .build();
                entityManager.persist(organizer);

                Venue venue = Venue.builder()
                                .name("Zorlu PSM Main Stage")
                                .city("Istanbul")
                                .address("Besiktas")
                                .build();
                entityManager.persist(venue);

                LocalDateTime eventDate = LocalDateTime.now().plusDays(7);
                testEvent = Event.builder()
                                .userId(organizer.getId())
                                .venueId(venue.getId())
                                .name("Classical Symphony")
                                .date(eventDate)
                                .endDate(eventDate.plusHours(3))
                                .status(EventStatus.PUBLISHED)
                                .build();
                entityManager.persist(testEvent);
                entityManager.flush();
        }

        @Test
        @DisplayName("Should find seat by eventId and seatCode")
        void shouldFindByEventIdAndSeatCode() {
                // Arrange
                Seat seat = Seat.builder()
                                .eventId(testEvent.getId())
                                .seatCode("A-101")
                                .price(new BigDecimal("250.00"))
                                .status(SeatStatus.AVAILABLE)
                                .build();
                entityManager.persistAndFlush(seat);
                entityManager.clear();

                // Act
                Optional<Seat> found = seatRepository.findByEventIdAndSeatCode(testEvent.getId(), "A-101");

                // Assert
                assertThat(found).isPresent();
                assertThat(found.get().getSeatCode()).isEqualTo("A-101");
                assertThat(found.get().getPrice()).isEqualByComparingTo("250.00");
        }

        @Test
        @DisplayName("Should filter seats by eventId and SeatStatus")
        void shouldFindByEventIdAndStatus() {
                // Arrange
                Seat seat1 = Seat.builder()
                                .eventId(testEvent.getId())
                                .seatCode("B-1")
                                .price(new BigDecimal("150.00"))
                                .status(SeatStatus.AVAILABLE)
                                .build();
                Seat seat2 = Seat.builder()
                                .eventId(testEvent.getId())
                                .seatCode("B-2")
                                .price(new BigDecimal("150.00"))
                                .status(SeatStatus.LOCKED)
                                .build();
                Seat seat3 = Seat.builder()
                                .eventId(testEvent.getId())
                                .seatCode("B-3")
                                .price(new BigDecimal("150.00"))
                                .status(SeatStatus.SOLD)
                                .build();

                entityManager.persist(seat1);
                entityManager.persist(seat2);
                entityManager.persist(seat3);
                entityManager.flush();
                entityManager.clear();

                // Act
                List<Seat> availableSeats = seatRepository.findByEventIdAndStatus(testEvent.getId(),
                                SeatStatus.AVAILABLE);

                // Assert
                assertThat(availableSeats).hasSize(1);
                assertThat(availableSeats.get(0).getSeatCode()).isEqualTo("B-1");
        }

        @Test
        @DisplayName("Should count seats by eventId and status accurately")
        void shouldCountByEventIdAndStatus() {
                // Arrange
                Seat seat1 = Seat.builder().eventId(testEvent.getId()).seatCode("C-1").price(new BigDecimal("100.00"))
                                .status(SeatStatus.AVAILABLE).build();
                Seat seat2 = Seat.builder().eventId(testEvent.getId()).seatCode("C-2").price(new BigDecimal("100.00"))
                                .status(SeatStatus.AVAILABLE).build();
                Seat seat3 = Seat.builder().eventId(testEvent.getId()).seatCode("C-3").price(new BigDecimal("100.00"))
                                .status(SeatStatus.SOLD).build();

                entityManager.persist(seat1);
                entityManager.persist(seat2);
                entityManager.persist(seat3);
                entityManager.flush();
                entityManager.clear();

                // Act & Assert
                assertThat(seatRepository.countByEventIdAndStatus(testEvent.getId(), SeatStatus.AVAILABLE))
                                .isEqualTo(2);
                assertThat(seatRepository.countByEventIdAndStatus(testEvent.getId(), SeatStatus.SOLD)).isEqualTo(1);
        }

        @Test
        @DisplayName("Should check existence of seat by eventId and seatCode")
        void shouldCheckExistsByEventIdAndSeatCode() {
                // Arrange
                Seat seat = Seat.builder()
                                .eventId(testEvent.getId())
                                .seatCode("VIP-1")
                                .price(new BigDecimal("1000.00"))
                                .status(SeatStatus.AVAILABLE)
                                .build();
                entityManager.persistAndFlush(seat);
                entityManager.clear();

                // Act & Assert
                assertThat(seatRepository.existsByEventIdAndSeatCode(testEvent.getId(), "VIP-1")).isTrue();
                assertThat(seatRepository.existsByEventIdAndSeatCode(testEvent.getId(), "VIP-999")).isFalse();
        }

        @Test
        @DisplayName("Should find seats by eventId and status paged")
        void shouldFindSeatsByEventIdAndStatusPaged() {
                // Arrange
                Seat seat = Seat.builder()
                                .eventId(testEvent.getId())
                                .seatCode("BALCONY-1")
                                .price(new BigDecimal("150.00"))
                                .status(SeatStatus.AVAILABLE)
                                .build();
                entityManager.persistAndFlush(seat);
                entityManager.clear();

                // Act
                Page<Seat> result = seatRepository.findByEventIdAndStatus(
                                testEvent.getId(), SeatStatus.AVAILABLE,
                                org.springframework.data.domain.PageRequest.of(0, 10));

                // Assert
                assertThat(result.getContent()).anyMatch(s -> s.getSeatCode().equals("BALCONY-1"));
        }
}
