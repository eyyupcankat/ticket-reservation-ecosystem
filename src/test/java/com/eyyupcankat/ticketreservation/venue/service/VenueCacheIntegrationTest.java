package com.eyyupcankat.ticketreservation.venue.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.dto.EventResponseDto;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.event.service.EventService;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import com.eyyupcankat.ticketreservation.venue.dto.VenueResponseDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueUpdateRequestDto;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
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

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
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
 * {@link VenueService} Redis Cache-Aside ({@code @Cacheable}, {@code @CacheEvict}),
 * {@code Venue -> Event} Snapshot Politikası ve Fail-Open ({@code CacheErrorHandler}) entegrasyon testleri.
 */
@SpringBootTest
@DisplayName("Venue Redis Cache Integration Tests")
class VenueCacheIntegrationTest {

    @Autowired
    private VenueService venueService;

    @Autowired
    private EventService eventService;

    @MockitoSpyBean
    private VenueRepository venueRepository;

    @MockitoSpyBean
    private EventRepository eventRepository;

    @MockitoSpyBean
    private CacheManager cacheManager;

    @Autowired
    private UserRepository userRepository;

    private final List<UUID> createdEventIds = new ArrayList<>();
    private final List<UUID> createdVenueIds = new ArrayList<>();
    private final List<UUID> createdUserIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        clearCaches();
        clearInvocations(venueRepository, eventRepository);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        clearCaches();
        createdEventIds.forEach(id -> eventRepository.findById(id).ifPresent(e -> eventRepository.deleteById(id)));
        createdVenueIds.forEach(id -> venueRepository.findById(id).ifPresent(v -> venueRepository.deleteById(id)));
        createdUserIds.forEach(id -> userRepository.findById(id).ifPresent(u -> userRepository.deleteById(id)));
    }

    private void clearCaches() {
        Cache venuesCache = cacheManager.getCache("venues");
        if (venuesCache != null) {
            venuesCache.clear();
        }
        Cache eventsCache = cacheManager.getCache("events");
        if (eventsCache != null) {
            eventsCache.clear();
        }
    }

    private User createAdmin() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User admin = userRepository.save(User.builder()
                .email("admin.vcache." + suffix + "@example.com")
                .password("hash123")
                .role(Role.ADMIN)
                .isVerified(true)
                .build());
        createdUserIds.add(admin.getId());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        admin.getEmail(),
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))
                )
        );
        return admin;
    }

    private Venue createVenue() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Venue venue = venueRepository.save(Venue.builder()
                .name("Zorlu PSM " + suffix)
                .city("Istanbul")
                .address("Levazim " + suffix)
                .capacity(2500)
                .build());
        createdVenueIds.add(venue.getId());
        return venue;
    }

    @Test
    @DisplayName("Cache Hit: İkinci getVenueById Redis'ten döner ve LocalDateTime alanları korunur")
    void getVenueById_ShouldCacheDtoAndHitRedisOnSecondCall() {
        Venue venue = createVenue();
        clearInvocations(venueRepository);

        VenueResponseDto first = venueService.getVenueById(venue.getId());
        VenueResponseDto second = venueService.getVenueById(venue.getId());

        verify(venueRepository, times(1)).findById(venue.getId());
        assertThat(second.getId()).isEqualTo(venue.getId());
        assertThat(second.getName()).isEqualTo(venue.getName());
        assertThat(second.getCity()).isEqualTo("Istanbul");
        assertThat(second.getCapacity()).isEqualTo(2500);
        assertThat(second.getCreatedAt()).isEqualTo(first.getCreatedAt());
        assertThat(second.getUpdatedAt()).isEqualTo(first.getUpdatedAt());
    }

    @Test
    @DisplayName("Cache Eviction & Snapshot Policy: updateVenue yalnızca venues önbelleğini temizler, events önbelleğine dokunmaz")
    void updateVenue_ShouldEvictVenuesCacheOnlyAndPreserveEventSnapshotCache() {
        User admin = createAdmin();
        Venue venue = createVenue();
        String originalVenueName = venue.getName();

        LocalDateTime start = LocalDateTime.now().plusDays(10).withNano(0);
        Event event = eventRepository.save(Event.builder()
                .userId(admin.getId())
                .venueId(venue.getId())
                .venueName(originalVenueName)
                .venueAddress(venue.getAddress())
                .name("Snapshot Concert")
                .date(start)
                .endDate(start.plusHours(2))
                .status(EventStatus.PUBLISHED)
                .build());
        createdEventIds.add(event.getId());

        // Hem venues hem events önbelleğini ısıt
        venueService.getVenueById(venue.getId());
        eventService.getEventById(event.getId());
        clearInvocations(venueRepository, eventRepository);

        VenueUpdateRequestDto updateDto = VenueUpdateRequestDto.builder()
                .name("Updated Venue Name")
                .city("Ankara")
                .address("New Address " + UUID.randomUUID().toString().substring(0, 6))
                .capacity(4000)
                .build();

        venueService.updateVenue(venue.getId(), updateDto);

        // venues önbelleği temizlendiği için güncel veri DB'den okunur
        VenueResponseDto updatedVenue = venueService.getVenueById(venue.getId());
        assertThat(updatedVenue.getName()).isEqualTo("Updated Venue Name");
        assertThat(updatedVenue.getCity()).isEqualTo("Ankara");
        assertThat(updatedVenue.getCapacity()).isEqualTo(4000);
        verify(venueRepository, times(2)).findById(venue.getId()); // 1x updateVenue, 1x getVenueById

        // events önbelleği temizlenmemeli (Snapshot politikası)
        EventResponseDto cachedEvent = eventService.getEventById(event.getId());
        assertThat(cachedEvent.getVenueName()).isEqualTo(originalVenueName);
        verify(eventRepository, times(0)).findById(event.getId());
    }

    @Test
    @DisplayName("Cache Eviction: deleteVenue önbelleği temizler ve sonraki getVenueById VENUE_NOT_FOUND fırlatır")
    void deleteVenue_ShouldEvictCache() {
        Venue venue = createVenue();

        // Önbelleği ısıt
        venueService.getVenueById(venue.getId());

        venueService.deleteVenue(venue.getId());

        assertThatThrownBy(() -> venueService.getVenueById(venue.getId()))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.VENUE_NOT_FOUND));
    }

    @Test
    @DisplayName("Fail-Open: Redis RedisException fırlattığında CacheErrorHandler hatayı yutar ve DB'den yanıt döner")
    void getVenueById_WhenRedisThrowsRedisException_ShouldFailOpenAndReturnFromDb() {
        Venue venue = createVenue();
        clearInvocations(venueRepository);

        Cache realCache = cacheManager.getCache("venues");
        assertThat(realCache).isNotNull();
        Cache failingCache = spy(realCache);
        doThrow(new RedisException("Simulated Redis connection failure"))
                .when(failingCache).get(venue.getId());
        doThrow(new RedisException("Simulated Redis connection failure"))
                .when(failingCache).put(any(), any());
        doReturn(failingCache).when(cacheManager).getCache("venues");

        VenueResponseDto result = venueService.getVenueById(venue.getId());

        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo(venue.getId());
        assertThat(result.getName()).isEqualTo(venue.getName());
        verify(venueRepository, times(1)).findById(venue.getId());
    }
}
