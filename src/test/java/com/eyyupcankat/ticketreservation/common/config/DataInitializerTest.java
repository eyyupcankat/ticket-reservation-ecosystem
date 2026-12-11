package com.eyyupcankat.ticketreservation.common.config;

import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import com.eyyupcankat.ticketreservation.venue.entity.MongoVenueSeatMap;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import com.eyyupcankat.ticketreservation.venue.repository.MongoVenueMapRepository;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("DataInitializer Unit Tests")
class DataInitializerTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private VenueRepository venueRepository;

    @Mock
    private EventRepository eventRepository;

    @Mock
    private MongoVenueMapRepository mongoVenueMapRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private DataInitializer dataInitializer;

    @Captor
    private ArgumentCaptor<List<User>> userListCaptor;

    @Captor
    private ArgumentCaptor<List<Venue>> venueListCaptor;

    @Captor
    private ArgumentCaptor<MongoVenueSeatMap> seatMapCaptor;

    @Captor
    private ArgumentCaptor<Event> eventCaptor;

    @Test
    @DisplayName("run: Veritabanında admin yoksa tüm dev verilerini eksiksiz tohumlar")
    void shouldSeedAllDataWhenDatabaseIsEmpty() {
        // GIVEN
        ReflectionTestUtils.setField(dataInitializer, "devAdminPassword", "test-admin-pass");
        ReflectionTestUtils.setField(dataInitializer, "devOrganizerPassword", "test-org-pass");
        given(userRepository.existsByEmailIgnoreCase("admin@ticketreservation.com")).willReturn(false);
        given(passwordEncoder.encode(any())).willReturn("$2a$12$hashedPassword");

        UUID adminId = UUID.randomUUID();
        UUID org1Id = UUID.randomUUID();
        UUID org2Id = UUID.randomUUID();

        User admin = User.builder().email("admin@ticketreservation.com").role(Role.ADMIN).isVerified(true).build();
        admin.setId(adminId);

        User org1 = User.builder().email("organizer1@ticketreservation.com").role(Role.ORGANIZER).isVerified(true).build();
        org1.setId(org1Id);

        User org2 = User.builder().email("organizer2@ticketreservation.com").role(Role.ORGANIZER).isVerified(false).build();
        org2.setId(org2Id);

        given(userRepository.saveAll(any())).willReturn(List.of(admin, org1, org2));

        UUID venueId = UUID.randomUUID();
        Venue zorluPsm = Venue.builder().name("Zorlu PSM").city("Istanbul").address("Besiktas").capacity(5000).build();
        zorluPsm.setId(venueId);

        given(venueRepository.save(any(Venue.class))).willReturn(zorluPsm);

        // WHEN
        dataInitializer.run();

        // THEN
        // 1. Kullanıcı doğrulamaları
        verify(userRepository).saveAll(userListCaptor.capture());
        List<User> capturedUsers = userListCaptor.getValue();
        assertThat(capturedUsers).hasSize(3);
        assertThat(capturedUsers).extracting(User::getEmail)
                .containsExactlyInAnyOrder("admin@ticketreservation.com", "organizer1@ticketreservation.com", "organizer2@ticketreservation.com");

        // 2. Mekan doğrulamaları
        verify(venueRepository).save(any(Venue.class));
        verify(venueRepository).saveAll(venueListCaptor.capture());
        List<Venue> capturedVenues = venueListCaptor.getValue();
        assertThat(capturedVenues).hasSize(2);
        assertThat(capturedVenues).extracting(Venue::getName)
                .containsExactlyInAnyOrder("Volkswagen Arena", "Congresium Ankara");

        // 3. MongoDB kroki doğrulaması
        verify(mongoVenueMapRepository).save(seatMapCaptor.capture());
        MongoVenueSeatMap capturedMap = seatMapCaptor.getValue();
        assertThat(capturedMap.getVenueId()).isEqualTo(venueId);
        assertThat(capturedMap.getLayoutJson()).contains("VIP");

        // 4. Konser etkinliği doğrulaması
        verify(eventRepository).save(eventCaptor.capture());
        Event capturedEvent = eventCaptor.getValue();
        assertThat(capturedEvent.getName()).contains("Coldplay");
        assertThat(capturedEvent.getUserId()).isEqualTo(org1Id);
        assertThat(capturedEvent.getVenueId()).isEqualTo(venueId);
        assertThat(capturedEvent.isVerified()).isTrue();
    }

    @Test
    @DisplayName("run: Veritabanında admin zaten varsa tohumlamayı atlar (Idempotent)")
    void shouldSkipSeedingWhenDataAlreadyExists() {
        // GIVEN: Admin kullanıcısı zaten mevcut
        given(userRepository.existsByEmailIgnoreCase("admin@ticketreservation.com")).willReturn(true);

        // WHEN
        dataInitializer.run();

        // THEN: Hiçbir repository'nin save metodu çağrılmamalıdır
        verify(userRepository, never()).saveAll(any());
        verify(venueRepository, never()).save(any());
        verify(venueRepository, never()).saveAll(any());
        verify(mongoVenueMapRepository, never()).save(any());
        verify(eventRepository, never()).save(any());
    }

    @Test
    @DisplayName("run: Geliştirme tohumlama parolaları eksikse fail-secure olarak tohumlamayı atlar")
    void shouldSkipSeedingWhenDevSeedPasswordsAreMissing() {
        // GIVEN: Admin yok ancak seed parolaları ortam değişkeninden enjekte edilmemiş
        given(userRepository.existsByEmailIgnoreCase("admin@ticketreservation.com")).willReturn(false);
        ReflectionTestUtils.setField(dataInitializer, "devAdminPassword", "");
        ReflectionTestUtils.setField(dataInitializer, "devOrganizerPassword", "test-org-pass");

        // WHEN
        dataInitializer.run();

        // THEN: Hiçbir repository'ye yazma yapılmaz
        verify(userRepository, never()).saveAll(any());
        verify(venueRepository, never()).save(any());
        verify(venueRepository, never()).saveAll(any());
        verify(mongoVenueMapRepository, never()).save(any());
        verify(eventRepository, never()).save(any());
    }
}

