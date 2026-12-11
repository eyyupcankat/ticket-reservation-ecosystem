package com.eyyupcankat.ticketreservation.ticket.service;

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
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Bilet satın alma eşzamanlılık (Concurrency), Dağıtık Kilit ve {@code @Version}
 * Optimistic Locking entegrasyon testleri.
 *
 * <p><b>Test Edilen Savunma Katmanları:</b>
 * <ul>
 *   <li><b>1. Katman (Redisson Distributed Lock):</b> Aynı anda aynı kilitli koltuğu satın almaya
 *       çalışan 2 bağımsız thread'den yalnızca 1'i başarılı olur, diğeri reddedilir ve DB'de
 *       asla mükerrer bilet üretilmez.</li>
 *   <li><b>2. Katman (Optimistic Locking @Version - Defense-in-Depth):</b> İki ayrı transaction
 *       aynı {@code version} ile koltuğu okuyup eşzamanlı güncellediğinde yalnızca 1'i commit
 *       edebilir, diğeri {@link ObjectOptimisticLockingFailureException} alır.</li>
 * </ul>
 */
@SpringBootTest
@DisplayName("Ticket Purchase Concurrency & Optimistic Locking Integration Tests")
class TicketPurchaseConcurrencyIntegrationTest {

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

    @Autowired
    private PlatformTransactionManager transactionManager;

    private UUID createdUserId;
    private UUID createdOrganizerId;
    private UUID createdVenueId;
    private UUID createdEventId;
    private UUID createdSeatId;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        if (createdSeatId != null) {
            ticketRepository.findAll().stream()
                    .filter(t -> createdSeatId.equals(t.getSeatId()))
                    .forEach(t -> ticketRepository.deleteById(t.getId()));
            seatRepository.deleteById(createdSeatId);
        }
        if (createdEventId != null) {
            eventRepository.deleteById(createdEventId);
        }
        if (createdVenueId != null) {
            venueRepository.deleteById(createdVenueId);
        }
        if (createdUserId != null) {
            userRepository.deleteById(createdUserId);
        }
        if (createdOrganizerId != null) {
            userRepository.deleteById(createdOrganizerId);
        }
    }

    private Seat createTestFixture() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User organizer = userRepository.save(User.builder()
                .email("org.conc." + suffix + "@example.com")
                .password("hash123")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .subMerchantKey("sub-merchant-conc-" + suffix)
                .build());
        createdOrganizerId = organizer.getId();

        User customer = userRepository.save(User.builder()
                .email("buyer.conc." + suffix + "@example.com")
                .password("hash123")
                .role(Role.USER)
                .isVerified(true)
                .build());
        createdUserId = customer.getId();

        Venue venue = venueRepository.save(Venue.builder()
                .name("Concurrency Hall " + suffix)
                .city("Istanbul")
                .address("Concurrency St " + suffix)
                .capacity(500)
                .build());
        createdVenueId = venue.getId();

        LocalDateTime start = LocalDateTime.now().plusDays(15);
        Event event = eventRepository.save(Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .venueName(venue.getName())
                .name("Concurrency Concert " + suffix)
                .date(start)
                .endDate(start.plusHours(2))
                .status(EventStatus.PUBLISHED)
                .build());
        createdEventId = event.getId();

        Seat seat = seatRepository.save(Seat.builder()
                .eventId(event.getId())
                .seatCode("CONC-A1-" + suffix)
                .price(BigDecimal.valueOf(600.00))
                .status(SeatStatus.LOCKED)
                .lockedBy(customer.getId())
                .lockExpiresAt(Instant.now().plusSeconds(600))
                .build());
        createdSeatId = seat.getId();
        return seat;
    }

    @Test
    @DisplayName("İki bağımsız thread aynı anda aynı kilitli koltuğu satın almaya çalıştığında yalnızca 1 bilet üretilir")
    void purchaseTicket_WhenTwoThreadsRaceSimultaneously_OnlyOneShouldSucceed() throws Exception {
        Seat seat = createTestFixture();
        User customer = userRepository.findById(createdUserId).orElseThrow();
        Long initialVersion = seat.getVersion();

        TicketPurchaseRequestDto requestDto = TicketPurchaseRequestDto.builder()
                .userId(customer.getId())
                .eventId(createdEventId)
                .seatId(seat.getId())
                .cardToken("tok_test_card_123")
                .build();

        CountDownLatch readyLatch = new CountDownLatch(2);
        CountDownLatch startLatch = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);

        Runnable purchaseTask = () -> {
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(
                            customer.getEmail(),
                            null,
                            List.of(new SimpleGrantedAuthority("ROLE_USER"))
                    )
            );
            try {
                readyLatch.countDown();
                startLatch.await(5, TimeUnit.SECONDS);
                TicketResponseDto result = ticketService.purchaseTicket(requestDto);
                if (result != null) {
                    successCount.incrementAndGet();
                }
            } catch (Exception ex) {
                failureCount.incrementAndGet();
            } finally {
                SecurityContextHolder.clearContext();
            }
        };

        CompletableFuture<Void> future1 = CompletableFuture.runAsync(purchaseTask);
        CompletableFuture<Void> future2 = CompletableFuture.runAsync(purchaseTask);

        assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
        startLatch.countDown();

        CompletableFuture.allOf(future1, future2).get(10, TimeUnit.SECONDS);

        assertThat(successCount.get()).isEqualTo(1);
        assertThat(failureCount.get()).isEqualTo(1);

        Seat reloadedSeat = seatRepository.findById(seat.getId()).orElseThrow();
        assertThat(reloadedSeat.getStatus()).isEqualTo(SeatStatus.SOLD);
        assertThat(reloadedSeat.getVersion()).isEqualTo(initialVersion + 1);
        assertThat(ticketRepository.existsBySeatId(seat.getId())).isTrue();
    }

    @Test
    @DisplayName("Optimistic Locking (@Version): Aynı versiyonla eşzamanlı DB güncellemesinde 2. transaction ObjectOptimisticLockingFailureException fırlatır")
    void optimisticLocking_WhenTwoTransactionsUpdateSameSeatVersion_SecondShouldFail() throws Exception {
        Seat seat = createTestFixture();

        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        CountDownLatch bothLoadedLatch = new CountDownLatch(2);
        CountDownLatch firstCommittedLatch = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger optimisticLockFailureCount = new AtomicInteger(0);

        CompletableFuture<Void> tx1 = CompletableFuture.runAsync(() -> txTemplate.executeWithoutResult(status -> {
            Seat s1 = seatRepository.findById(seat.getId()).orElseThrow();
            bothLoadedLatch.countDown();
            try {
                bothLoadedLatch.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            s1.sell();
            seatRepository.saveAndFlush(s1);
            successCount.incrementAndGet();
        })).whenComplete((v, ex) -> firstCommittedLatch.countDown());

        CompletableFuture<Void> tx2 = CompletableFuture.runAsync(() -> {
            try {
                txTemplate.executeWithoutResult(status -> {
                    Seat s2 = seatRepository.findById(seat.getId()).orElseThrow();
                    bothLoadedLatch.countDown();
                    try {
                        bothLoadedLatch.await(5, TimeUnit.SECONDS);
                        firstCommittedLatch.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    s2.sell();
                    seatRepository.saveAndFlush(s2);
                });
            } catch (ObjectOptimisticLockingFailureException ex) {
                optimisticLockFailureCount.incrementAndGet();
            }
        });

        CompletableFuture.allOf(tx1, tx2).get(10, TimeUnit.SECONDS);

        assertThat(successCount.get()).isEqualTo(1);
        assertThat(optimisticLockFailureCount.get()).isEqualTo(1);
    }
}
