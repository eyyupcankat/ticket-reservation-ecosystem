package com.eyyupcankat.ticketreservation.event.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.dto.EventMetadataDto;
import com.eyyupcankat.ticketreservation.event.dto.EventResponseDto;
import com.eyyupcankat.ticketreservation.event.dto.EventStatusChangeRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventUpdateRequestDto;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.report.dto.EventReportCreateRequestDto;
import com.eyyupcankat.ticketreservation.report.entity.EventReport;
import com.eyyupcankat.ticketreservation.report.enums.ReportReason;
import com.eyyupcankat.ticketreservation.report.enums.ReportStatus;
import com.eyyupcankat.ticketreservation.report.repository.EventReportRepository;
import com.eyyupcankat.ticketreservation.report.service.EventReportService;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.client.RedisException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * {@link EventService} Redis Cache-Aside ({@code @Cacheable}, {@code @CacheEvict}) ve
 * Fail-Open ({@code CacheErrorHandler}) entegrasyon testleri.
 *
 * <p><b>Test Edilen Mimari Garantiler:</b>
 * <ul>
 *   <li><b>Cache Hit &amp; İzolasyon:</b> İlk {@code getEventById} veritabanına gider, ikinci çağrı
 *       Redis'ten döner; {@link LocalDateTime} ve {@link EventMetadataDto} kayıpsız deserialize edilir
 *       ve HTTP {@link ObjectMapper} polimorfik tip bilgisi ({@code @class}) ile kirletilmez.</li>
 *   <li><b>Cache Eviction (Transaction-Aware):</b> {@code updateEvent}, her iki
 *       {@code updateEventStatus} overload'ı, {@code verifyEvent}, {@code deleteEvent} ve
 *       {@link EventReportService} üzerinden tetiklenen {@code suspendEventForFraud} işlemleri
 *       commit sonrası {@code events} önbelleğini temizler.</li>
 *   <li><b>Fail-Open Dayanıklılığı:</b> Redis katmanı {@link RedisException} fırlattığında
 *       {@code CacheErrorHandler} hatayı yutar ve istek veritabanından karşılanmaya devam eder.</li>
 * </ul>
 */
@SpringBootTest
@DisplayName("Event Redis Cache Integration Tests")
class EventCacheIntegrationTest {

    @Autowired
    private EventService eventService;

    @Autowired
    private EventReportService eventReportService;

    @MockitoSpyBean
    private EventRepository eventRepository;

    @MockitoSpyBean
    private CacheManager cacheManager;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private VenueRepository venueRepository;

    @Autowired
    private SeatRepository seatRepository;

    @Autowired
    private TicketRepository ticketRepository;

    @Autowired
    private EventReportRepository eventReportRepository;

    @Autowired
    private ObjectMapper httpObjectMapper;

    private final List<UUID> createdReportIds = new ArrayList<>();
    private final List<UUID> createdTicketIds = new ArrayList<>();
    private final List<UUID> createdSeatIds = new ArrayList<>();
    private final List<UUID> createdEventIds = new ArrayList<>();
    private final List<UUID> createdVenueIds = new ArrayList<>();
    private final List<UUID> createdUserIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        clearCaches();
        clearInvocations(eventRepository);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        clearCaches();
        createdReportIds.forEach(id -> eventReportRepository.findById(id).ifPresent(r -> eventReportRepository.deleteById(id)));
        createdTicketIds.forEach(id -> ticketRepository.findById(id).ifPresent(t -> ticketRepository.deleteById(id)));
        createdSeatIds.forEach(id -> seatRepository.findById(id).ifPresent(s -> seatRepository.deleteById(id)));
        createdEventIds.forEach(id -> eventRepository.findById(id).ifPresent(e -> eventRepository.deleteById(id)));
        createdVenueIds.forEach(id -> venueRepository.findById(id).ifPresent(v -> venueRepository.deleteById(id)));
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(u -> userRepository.deleteById(id)));
    }

    private void clearCaches() {
        Cache eventsCache = cacheManager.getCache("events");
        if (eventsCache != null) {
            eventsCache.clear();
        }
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

    private User createUser(String prefix, Role role) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User user = userRepository.save(User.builder()
                .email(prefix + "." + suffix + "@example.com")
                .password("hash123")
                .role(role)
                .isVerified(true)
                .build());
        createdUserIds.add(user.getId());
        return user;
    }

    private Venue createVenue() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Venue venue = venueRepository.save(Venue.builder()
                .name("Cache Arena " + suffix)
                .city("Istanbul")
                .address("Cache Cad. " + suffix)
                .capacity(1000)
                .build());
        createdVenueIds.add(venue.getId());
        return venue;
    }

    private Event createEvent(User organizer, Venue venue, EventStatus status) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        LocalDateTime start = LocalDateTime.now().plusDays(20).withNano(0);
        LocalDateTime end = start.plusHours(3);

        EventMetadataDto metadata = EventMetadataDto.builder()
                .artists(List.of("Metallica", "Gojira"))
                .ageRestriction(18)
                .doorsOpenTime("19:00")
                .guidelines(List.of("No cameras"))
                .extraAttributes(Map.of("vipLoungeAvailable", true))
                .build();

        Event event = eventRepository.save(Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .venueName(venue.getName())
                .venueAddress(venue.getAddress())
                .name("Cache Fest " + suffix)
                .date(start)
                .endDate(end)
                .eventDetails(metadata)
                .isVerified(false)
                .status(status)
                .build());
        createdEventIds.add(event.getId());
        return event;
    }

    @Test
    @DisplayName("Cache Hit: İkinci getEventById Redis'ten döner, LocalDateTime & EventMetadataDto korunur ve HTTP ObjectMapper izole kalır")
    void getEventById_ShouldCacheDtoAndPreserveTypesWithoutPollutingHttpObjectMapper() throws Exception {
        User organizer = createUser("org.cache.hit", Role.ORGANIZER);
        Venue venue = createVenue();
        Event event = createEvent(organizer, venue, EventStatus.PUBLISHED);
        clearInvocations(eventRepository);

        // 1. İlk çağrı DB'ye gitmeli (Cache Miss)
        EventResponseDto firstResult = eventService.getEventById(event.getId());
        // 2. İkinci çağrı Redis'ten dönmeli (Cache Hit)
        EventResponseDto secondResult = eventService.getEventById(event.getId());

        verify(eventRepository, times(1)).findById(event.getId());

        assertThat(secondResult.getId()).isEqualTo(event.getId());
        assertThat(secondResult.getName()).isEqualTo(event.getName());
        assertThat(secondResult.getDate()).isEqualTo(firstResult.getDate());
        assertThat(secondResult.getEndDate()).isEqualTo(firstResult.getEndDate());
        assertThat(secondResult.getEventDetails()).isNotNull();
        assertThat(secondResult.getEventDetails().getArtists()).containsExactly("Metallica", "Gojira");
        assertThat(secondResult.getEventDetails().getAgeRestriction()).isEqualTo(18);
        assertThat(secondResult.getEventDetails().getDoorsOpenTime()).isEqualTo("19:00");
        assertThat(secondResult.getEventDetails().getGuidelines()).containsExactly("No cameras");
        assertThat(secondResult.getEventDetails().getExtraAttributes()).containsEntry("vipLoungeAvailable", true);

        // HTTP ObjectMapper izole kalmalı (polimorfik @class alanı üretmemeli)
        String httpJson = httpObjectMapper.writeValueAsString(secondResult);
        assertThat(httpJson).doesNotContain("@class");
    }

    @Test
    @DisplayName("Cache Eviction: updateEvent önbelleği temizler ve sonraki getEventById güncel veriyi döner")
    void updateEvent_ShouldEvictCache() {
        User organizer = createUser("org.cache.upd", Role.ORGANIZER);
        Venue venue = createVenue();
        Event event = createEvent(organizer, venue, EventStatus.DRAFT);

        // Önbelleği ısıt
        eventService.getEventById(event.getId());
        clearInvocations(eventRepository);

        LocalDateTime newStart = LocalDateTime.now().plusDays(30).withNano(0);
        EventUpdateRequestDto updateDto = EventUpdateRequestDto.builder()
                .name("Updated Cache Fest")
                .date(newStart)
                .endDate(newStart.plusHours(4))
                .venueId(venue.getId())
                .eventDetails(event.getEventDetails())
                .build();

        eventService.updateEvent(event.getId(), updateDto);

        EventResponseDto afterUpdate = eventService.getEventById(event.getId());
        assertThat(afterUpdate.getName()).isEqualTo("Updated Cache Fest");
        assertThat(afterUpdate.getDate()).isEqualTo(newStart);
        verify(eventRepository, times(2)).findById(event.getId()); // 1x updateEvent, 1x getEventById
    }

    @Test
    @DisplayName("Cache Eviction: Her iki updateEventStatus overload'ı da önbelleği temizler (Self-Invocation koruması)")
    void updateEventStatus_BothOverloads_ShouldEvictCache() {
        User organizer = createUser("org.cache.status", Role.ORGANIZER);
        Venue venue = createVenue();
        Event event = createEvent(organizer, venue, EventStatus.DRAFT);
        authenticateAs(organizer);

        // 1. Overload: updateEventStatus(UUID, EventStatusChangeRequestDto) -> DRAFT -> PUBLISHED
        eventService.getEventById(event.getId());
        eventService.updateEventStatus(
                event.getId(),
                EventStatusChangeRequestDto.builder().targetStatus(EventStatus.PUBLISHED).build()
        );
        EventResponseDto afterPublish = eventService.getEventById(event.getId());
        assertThat(afterPublish.getStatus()).isEqualTo(EventStatus.PUBLISHED);

        // 2. Overload: updateEventStatus(UUID, EventStatus) -> PUBLISHED -> SUSPENDED
        eventService.updateEventStatus(event.getId(), EventStatus.SUSPENDED);
        EventResponseDto afterSuspend = eventService.getEventById(event.getId());
        assertThat(afterSuspend.getStatus()).isEqualTo(EventStatus.SUSPENDED);
    }

    @Test
    @DisplayName("Cache Eviction: verifyEvent önbelleği temizler")
    void verifyEvent_ShouldEvictCache() {
        User organizer = createUser("org.cache.ver", Role.ORGANIZER);
        Venue venue = createVenue();
        Event event = createEvent(organizer, venue, EventStatus.DRAFT);

        EventResponseDto before = eventService.getEventById(event.getId());
        assertThat(before.isVerified()).isFalse();

        eventService.verifyEvent(event.getId());

        EventResponseDto after = eventService.getEventById(event.getId());
        assertThat(after.isVerified()).isTrue();
    }

    @Test
    @DisplayName("Cache Eviction: deleteEvent önbelleği temizler ve sonraki getEventById EVENT_NOT_FOUND fırlatır")
    void deleteEvent_ShouldEvictCache() {
        User organizer = createUser("org.cache.del", Role.ORGANIZER);
        Venue venue = createVenue();
        Event event = createEvent(organizer, venue, EventStatus.DRAFT);

        // Önbelleği ısıt
        eventService.getEventById(event.getId());

        eventService.deleteEvent(event.getId());

        assertThatThrownBy(() -> eventService.getEventById(event.getId()))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.EVENT_NOT_FOUND));
    }

    @Test
    @DisplayName("Cache Eviction: Fraud otomatik askıya alma (suspendEventForFraud) önbelleği temizler")
    void reportEvent_WhenThresholdReached_ShouldEvictEventCacheViaSuspendEventForFraud() {
        User organizer = createUser("org.cache.fraud", Role.ORGANIZER);
        Venue venue = createVenue();
        Event event = createEvent(organizer, venue, EventStatus.PUBLISHED);

        // Önbelleği ısıt (PUBLISHED olarak cache'e yazılır)
        EventResponseDto cachedBefore = eventService.getEventById(event.getId());
        assertThat(cachedBefore.getStatus()).isEqualTo(EventStatus.PUBLISHED);

        // 4 adet doğrulanmış biletli müşteri şikayeti oluştur
        for (int i = 0; i < 4; i++) {
            User prevReporter = createUser("rep.prev." + i, Role.USER);
            EventReport prevReport = eventReportRepository.save(EventReport.builder()
                    .eventId(event.getId())
                    .reporterId(prevReporter.getId())
                    .reason(ReportReason.ORGANIZER_FRAUD)
                    .description("Fraud report " + i)
                    .status(ReportStatus.PENDING)
                    .isVerifiedBuyer(true)
                    .build());
            createdReportIds.add(prevReport.getId());
        }

        // 5. şikayetçi için bilet satın alma kaydı oluştur
        User fifthReporter = createUser("rep.fifth", Role.USER);
        Seat seat = seatRepository.save(Seat.builder()
                .eventId(event.getId())
                .seatCode("FRAUD-A1-" + UUID.randomUUID().toString().substring(0, 6))
                .price(BigDecimal.valueOf(250))
                .status(SeatStatus.SOLD)
                .build());
        createdSeatIds.add(seat.getId());

        Ticket ticket = ticketRepository.save(Ticket.builder()
                .userId(fifthReporter.getId())
                .seatId(seat.getId())
                .eventId(event.getId())
                .purchasePrice(BigDecimal.valueOf(250))
                .qrCodeHash("QR-" + UUID.randomUUID())
                .status(TicketStatus.COMPLETED)
                .build());
        createdTicketIds.add(ticket.getId());

        // 5. şikayet otomatik askıya almayı ve events cache eviction'ı tetikler
        eventReportService.reportEvent(
                event.getId(),
                EventReportCreateRequestDto.builder()
                        .reason(ReportReason.ORGANIZER_FRAUD)
                        .description("5th verified buyer report")
                        .build(),
                fifthReporter.getEmail()
        );

        // Sonraki getEventById önbellekten eski PUBLISHED yerine DB'den SUSPENDED dönmelidir
        EventResponseDto afterFraud = eventService.getEventById(event.getId());
        assertThat(afterFraud.getStatus()).isEqualTo(EventStatus.SUSPENDED);
    }

    @Test
    @DisplayName("Fail-Open: Redis RedisException fırlattığında CacheErrorHandler hatayı yutar ve DB'den yanıt döner")
    void getEventById_WhenRedisThrowsRedisException_ShouldFailOpenAndReturnFromDb() {
        User organizer = createUser("org.cache.failopen", Role.ORGANIZER);
        Venue venue = createVenue();
        Event event = createEvent(organizer, venue, EventStatus.PUBLISHED);
        clearInvocations(eventRepository);

        Cache realCache = cacheManager.getCache("events");
        assertThat(realCache).isNotNull();
        Cache failingCache = spy(realCache);
        doThrow(new RedisException("Simulated Redis connection failure"))
                .when(failingCache).get(event.getId());
        doThrow(new RedisException("Simulated Redis connection failure"))
                .when(failingCache).put(any(), any());
        doReturn(failingCache).when(cacheManager).getCache("events");

        EventResponseDto result = eventService.getEventById(event.getId());

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo(event.getId());
        assertThat(result.getName()).isEqualTo(event.getName());
        verify(eventRepository, times(1)).findById(event.getId());
    }
}
