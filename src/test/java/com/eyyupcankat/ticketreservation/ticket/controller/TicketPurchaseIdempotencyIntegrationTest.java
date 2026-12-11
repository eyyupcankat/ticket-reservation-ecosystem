package com.eyyupcankat.ticketreservation.ticket.controller;

import com.eyyupcankat.ticketreservation.common.idempotency.aspect.IdempotencyAspect;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Bilet satın alma ucu için uçtan uca AOP Idempotency + Redis + PostgreSQL entegrasyon testi.
 */
@SpringBootTest
@DisplayName("Ticket Purchase Idempotency Integration Tests")
class TicketPurchaseIdempotencyIntegrationTest {

    @Autowired
    private WebApplicationContext context;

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
    private RedissonClient redissonClient;

    @Autowired
    private ObjectMapper objectMapper;

    private MockMvc mockMvc;

    private User customer;
    private User otherCustomer;
    private User organizer;
    private Venue venue;
    private Event event;
    private Seat seat;
    private Seat otherSeat;
    private final List<String> redisKeysToClean = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        organizer = userRepository.save(User.builder()
                .email("org.idem." + suffix + "@example.com")
                .password("hash123")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .subMerchantKey("sub-merchant-idem-" + suffix)
                .build());

        customer = userRepository.save(User.builder()
                .email("buyer1.idem." + suffix + "@example.com")
                .password("hash123")
                .role(Role.USER)
                .isVerified(true)
                .build());

        otherCustomer = userRepository.save(User.builder()
                .email("buyer2.idem." + suffix + "@example.com")
                .password("hash123")
                .role(Role.USER)
                .isVerified(true)
                .build());

        venue = venueRepository.save(Venue.builder()
                .name("Idem Hall " + suffix)
                .city("Istanbul")
                .address("Idem St " + suffix)
                .capacity(500)
                .build());

        LocalDateTime start = LocalDateTime.now().plusDays(12);
        event = eventRepository.save(Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .venueName(venue.getName())
                .name("Idem Concert " + suffix)
                .date(start)
                .endDate(start.plusHours(2))
                .status(EventStatus.PUBLISHED)
                .build());

        seat = seatRepository.save(Seat.builder()
                .eventId(event.getId())
                .seatCode("IDEM-A1-" + suffix)
                .price(BigDecimal.valueOf(500.00))
                .status(SeatStatus.LOCKED)
                .lockedBy(customer.getId())
                .lockExpiresAt(Instant.now().plusSeconds(600))
                .build());

        otherSeat = seatRepository.save(Seat.builder()
                .eventId(event.getId())
                .seatCode("IDEM-A2-" + suffix)
                .price(BigDecimal.valueOf(500.00))
                .status(SeatStatus.LOCKED)
                .lockedBy(otherCustomer.getId())
                .lockExpiresAt(Instant.now().plusSeconds(600))
                .build());
    }

    @AfterEach
    void tearDown() {
        redisKeysToClean.forEach(k -> redissonClient.getBucket(k).delete());
        redisKeysToClean.clear();

        ticketRepository.findAll().stream()
                .filter(t -> seat.getId().equals(t.getSeatId()) || otherSeat.getId().equals(t.getSeatId()))
                .forEach(t -> ticketRepository.deleteById(t.getId()));
        seatRepository.deleteById(seat.getId());
        seatRepository.deleteById(otherSeat.getId());
        eventRepository.deleteById(event.getId());
        venueRepository.deleteById(venue.getId());
        userRepository.deleteById(customer.getId());
        userRepository.deleteById(otherCustomer.getId());
        userRepository.deleteById(organizer.getId());
    }

    @Test
    @DisplayName("Aynı Idempotency-Key ile art arda atılan 5 istekte yalnızca 1 bilet üretilir ve aynı yanıt döner")
    void purchaseTicket_WhenRepeated5TimesWithSameKey_ShouldCreateSingleTicket() throws Exception {
        String idemKey = "idem-" + UUID.randomUUID();
        redisKeysToClean.add("idempotency:" + customer.getEmail() + ":POST:/api/v1/tickets:" + idemKey);

        TicketPurchaseRequestDto requestDto = TicketPurchaseRequestDto.builder()
                .userId(customer.getId())
                .seatId(seat.getId())
                .eventId(event.getId())
                .cardToken("tok_test_card_123")
                .build();
        String payloadJson = objectMapper.writeValueAsString(requestDto);

        String firstTicketId = null;
        for (int i = 0; i < 5; i++) {
            MvcResult result = mockMvc.perform(post("/api/v1/tickets")
                            .with(user(customer.getEmail()).roles("USER"))
                            .header(IdempotencyAspect.IDEMPOTENCY_HEADER, idemKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payloadJson))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.payload.seatId").value(seat.getId().toString()))
                    .andReturn();

            JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
            String ticketId = root.path("payload").path("id").asText();
            if (firstTicketId == null) {
                firstTicketId = ticketId;
            } else {
                assertThat(ticketId).isEqualTo(firstTicketId);
            }
        }

        long ticketCountForSeat = ticketRepository.findAll().stream()
                .filter(t -> seat.getId().equals(t.getSeatId()))
                .count();
        assertThat(ticketCountForSeat).isEqualTo(1L);
    }

    @Test
    @DisplayName("Farklı kullanıcı aynı Idempotency-Key değerini gönderdiğinde izole olarak kendi işlemini yürütür")
    void purchaseTicket_WhenDifferentUserUsesSameIdempotencyKey_ShouldBeIsolated() throws Exception {
        String sharedKey = "shared-" + UUID.randomUUID();
        redisKeysToClean.add("idempotency:" + customer.getEmail() + ":POST:/api/v1/tickets:" + sharedKey);
        redisKeysToClean.add("idempotency:" + otherCustomer.getEmail() + ":POST:/api/v1/tickets:" + sharedKey);

        TicketPurchaseRequestDto req1 = TicketPurchaseRequestDto.builder()
                .userId(customer.getId()).seatId(seat.getId()).eventId(event.getId()).cardToken("tok_test_card_123").build();
        TicketPurchaseRequestDto req2 = TicketPurchaseRequestDto.builder()
                .userId(otherCustomer.getId()).seatId(otherSeat.getId()).eventId(event.getId()).cardToken("tok_test_card_456").build();

        MvcResult res1 = mockMvc.perform(post("/api/v1/tickets")
                        .with(user(customer.getEmail()).roles("USER"))
                        .header(IdempotencyAspect.IDEMPOTENCY_HEADER, sharedKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req1)))
                .andExpect(status().isCreated())
                .andReturn();

        MvcResult res2 = mockMvc.perform(post("/api/v1/tickets")
                        .with(user(otherCustomer.getEmail()).roles("USER"))
                        .header(IdempotencyAspect.IDEMPOTENCY_HEADER, sharedKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req2)))
                .andExpect(status().isCreated())
                .andReturn();

        String ticket1Id = objectMapper.readTree(res1.getResponse().getContentAsString()).path("payload").path("id").asText();
        String ticket2Id = objectMapper.readTree(res2.getResponse().getContentAsString()).path("payload").path("id").asText();
        assertThat(ticket1Id).isNotEqualTo(ticket2Id);
    }

    @Test
    @DisplayName("Idempotency-Key başlığı gönderilmezse 400 Bad Request (1017) döner")
    void purchaseTicket_WhenIdempotencyKeyMissing_ShouldReturn400() throws Exception {
        TicketPurchaseRequestDto req = TicketPurchaseRequestDto.builder()
                .userId(customer.getId()).seatId(seat.getId()).eventId(event.getId()).cardToken("tok_test_card_123").build();

        mockMvc.perform(post("/api/v1/tickets")
                        .with(user(customer.getEmail()).roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("1017"));
    }
}
