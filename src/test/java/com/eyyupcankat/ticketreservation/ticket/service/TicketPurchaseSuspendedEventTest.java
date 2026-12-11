package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Askıya Alınmış Etkinlik Bilet Satış Koruması Entegrasyon Testi (Ticket Purchase Guard).
 *
 * <p><b>Fail-Secure Doğrulaması:</b>
 * Topluluk şikayetleri ile SUSPENDED durumuna geçen etkinliklerde bilet alımı denendiğinde:
 * <ul>
 *   <li>Veritabanına bilet yazılmamalı,</li>
 *   <li>Koltuk durumu AVAILABLE kalmalı,</li>
 *   <li>HTTP 409 Conflict (EVENT_NOT_AVAILABLE_FOR_PURCHASE) istisnası fırlatılmalıdır.</li>
 * </ul>
 */
@SpringBootTest
@DisplayName("TicketPurchaseSuspendedEvent Integration Test")
class TicketPurchaseSuspendedEventTest {

    @Autowired
    private TicketService ticketService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private VenueRepository venueRepository;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private SeatRepository seatRepository;

    @Autowired
    private TicketRepository ticketRepository;

    private final List<UUID> seatIdsToClean = new ArrayList<>();
    private final List<UUID> eventIdsToClean = new ArrayList<>();
    private final List<UUID> venueIdsToClean = new ArrayList<>();
    private final List<UUID> userIdsToClean = new ArrayList<>();

    @AfterEach
    void clearSecurityContextAndCleanUp() {
        SecurityContextHolder.clearContext();
        seatIdsToClean.forEach(seatId -> {
            ticketRepository.findAll().stream()
                    .filter(t -> seatId.equals(t.getSeatId()))
                    .forEach(t -> ticketRepository.deleteById(t.getId()));
            seatRepository.deleteById(seatId);
        });
        eventIdsToClean.forEach(eventRepository::deleteById);
        venueIdsToClean.forEach(venueRepository::deleteById);
        userIdsToClean.forEach(userRepository::deleteById);
        seatIdsToClean.clear();
        eventIdsToClean.clear();
        venueIdsToClean.clear();
        userIdsToClean.clear();
    }

    private void authenticateAs(User user) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        user.getEmail(),
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()))
                )
        );
    }

    @Test
    @DisplayName("SUSPENDED durumundaki etkinliğe bilet satışı engellenmeli ve koltuk AVAILABLE kalmalıdır")
    void purchaseTicket_WhenEventSuspended_ShouldBlockPurchaseAndKeepSeatAvailable() {
        // 1. Arrange: Organizatör, Mekan, SUSPENDED Etkinlik, Koltuk ve Alıcı Müşteri
        User organizer = User.builder()
                .email("organizer.susp." + UUID.randomUUID().toString().substring(0, 6) + "@example.com")
                .password("hash123")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .subMerchantKey("sub-merchant-susp-" + UUID.randomUUID().toString().substring(0, 8))
                .build();
        userRepository.save(organizer);
        userIdsToClean.add(organizer.getId());

        User customer = User.builder()
                .email("buyer.susp." + UUID.randomUUID().toString().substring(0, 6) + "@example.com")
                .password("hash123")
                .role(Role.USER)
                .isVerified(true)
                .build();
        userRepository.save(customer);
        userIdsToClean.add(customer.getId());

        Venue venue = Venue.builder()
                .name("Harbiye Cemil Topuzlu")
                .city("Istanbul")
                .address("Sisli, Istanbul " + UUID.randomUUID().toString().substring(0, 6))
                .capacity(5000)
                .build();
        venueRepository.save(venue);
        venueIdsToClean.add(venue.getId());

        LocalDateTime start = LocalDateTime.now().plusDays(20);
        Event suspendedEvent = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .venueName(venue.getName())
                .name("Fraud Suspected Concert")
                .date(start)
                .endDate(start.plusHours(3))
                .status(EventStatus.SUSPENDED)
                .build();
        eventRepository.save(suspendedEvent);
        eventIdsToClean.add(suspendedEvent.getId());

        Seat seat = Seat.builder()
                .eventId(suspendedEvent.getId())
                .seatCode("CAT1-A-1")
                .price(BigDecimal.valueOf(450.00))
                .status(SeatStatus.AVAILABLE)
                .build();
        seatRepository.save(seat);
        seatIdsToClean.add(seat.getId());

        TicketPurchaseRequestDto requestDto = TicketPurchaseRequestDto.builder()
                .userId(customer.getId())
                .eventId(suspendedEvent.getId())
                .seatId(seat.getId())
                .cardToken("tok_test_card_123")
                .build();

        authenticateAs(customer);

        // 2. Act & Assert: Satın alma denendiğinde 409 fırlatılmalı
        assertThatThrownBy(() -> ticketService.purchaseTicket(requestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.EVENT_NOT_AVAILABLE_FOR_PURCHASE));

        // 3. Veritabanı Bütünlüğü: Koltuk AVAILABLE kalmalı, bilet kaydedilmemelidir
        Seat reloadedSeat = seatRepository.findById(seat.getId()).orElseThrow();
        assertThat(reloadedSeat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);

        boolean ticketExists = ticketRepository.existsBySeatId(seat.getId());
        assertThat(ticketExists).isFalse();
    }

    @Test
    @DisplayName("PUBLISHED durumundaki etkinliğe bilet satışı başarıyla tamamlanmalıdır")
    void purchaseTicket_WhenEventPublished_ShouldSucceed() {
        // 1. Arrange
        User organizer = User.builder()
                .email("organizer.pub." + UUID.randomUUID().toString().substring(0, 6) + "@example.com")
                .password("hash123")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .subMerchantKey("sub-merchant-pub-" + UUID.randomUUID().toString().substring(0, 8))
                .build();
        userRepository.save(organizer);
        userIdsToClean.add(organizer.getId());

        User customer = User.builder()
                .email("buyer.pub." + UUID.randomUUID().toString().substring(0, 6) + "@example.com")
                .password("hash123")
                .role(Role.USER)
                .isVerified(true)
                .build();
        userRepository.save(customer);
        userIdsToClean.add(customer.getId());

        Venue venue = Venue.builder()
                .name("Zorlu PSM Drama Stage")
                .city("Istanbul")
                .address("Besiktas, Istanbul " + UUID.randomUUID().toString().substring(0, 6))
                .capacity(1000)
                .build();
        venueRepository.save(venue);
        venueIdsToClean.add(venue.getId());

        LocalDateTime start = LocalDateTime.now().plusDays(25);
        Event publishedEvent = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .venueName(venue.getName())
                .name("Published Symphony")
                .date(start)
                .endDate(start.plusHours(3))
                .status(EventStatus.PUBLISHED)
                .build();
        eventRepository.save(publishedEvent);
        eventIdsToClean.add(publishedEvent.getId());

        Seat seat = Seat.builder()
                .eventId(publishedEvent.getId())
                .seatCode("VIP-1")
                .price(BigDecimal.valueOf(800.00))
                .status(SeatStatus.LOCKED)
                .lockedBy(customer.getId())
                .lockExpiresAt(Instant.now().plusSeconds(600))
                .build();
        seatRepository.save(seat);
        seatIdsToClean.add(seat.getId());

        TicketPurchaseRequestDto requestDto = TicketPurchaseRequestDto.builder()
                .userId(customer.getId())
                .eventId(publishedEvent.getId())
                .seatId(seat.getId())
                .cardToken("tok_test_card_123")
                .build();

        authenticateAs(customer);

        // 2. Act
        TicketResponseDto response = ticketService.purchaseTicket(requestDto);

        // 3. Assert
        assertThat(response).isNotNull();
        Seat reloadedSeat = seatRepository.findById(seat.getId()).orElseThrow();
        assertThat(reloadedSeat.getStatus()).isEqualTo(SeatStatus.SOLD);
    }
}

