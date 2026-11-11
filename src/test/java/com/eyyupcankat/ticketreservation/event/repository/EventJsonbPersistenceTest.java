package com.eyyupcankat.ticketreservation.event.repository;

import com.eyyupcankat.ticketreservation.event.dto.EventMetadataDto;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * PostgreSQL JSONB {@code event_details} sütununun Hibernate 6 {@code @JdbcTypeCode(SqlTypes.JSON)}
 * ve Jackson ile kayıpsız nesne serileştirme / deserileştirme JPA dilim testi.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DisplayName("Event PostgreSQL JSONB Persistence Tests")
class EventJsonbPersistenceTest {

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private EventRepository eventRepository;

    private User organizer;
    private Venue venue;

    @BeforeEach
    void setUp() {
        organizer = User.builder()
                .email("jsonb.organizer@example.com")
                .password("hash123")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .build();
        entityManager.persist(organizer);

        venue = Venue.builder()
                .name("KucukCiftlik Park")
                .city("Istanbul")
                .address("Macka, Harbiye")
                .build();
        entityManager.persist(venue);

        entityManager.flush();
    }

    @Test
    @DisplayName("GIVEN full EventMetadataDto WHEN persisted THEN load back flawlessly from PostgreSQL JSONB")
    void shouldPersistAndLoadEventMetadataDtoFlawlessly() {
        // GIVEN: Zengin JSONB detaylarına sahip etkinlik
        EventMetadataDto metadata = EventMetadataDto.builder()
                .artists(List.of("Metallica", "Gojira"))
                .ageRestriction(18)
                .doorsOpenTime("19:00")
                .guidelines(List.of("Profesyonel kamera sokulamaz", "Dışarıdan içecek getirilemez"))
                .extraAttributes(Map.of(
                        "stageName", "Main Stage",
                        "soundSystem", "Dolby Atmos",
                        "vipLounge", true
                ))
                .build();

        Event event = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .venueName(venue.getName())
                .venueAddress(venue.getAddress())
                .name("Heavy Metal Night 2026")
                .date(LocalDateTime.now().plusMonths(1))
                .endDate(LocalDateTime.now().plusMonths(1).plusHours(4))
                .status(EventStatus.PUBLISHED)
                .isVerified(true)
                .eventDetails(metadata)
                .build();

        Event persistedEvent = entityManager.persistAndFlush(event);

        // First-level cache'i temizleyerek okumanın kesinlikle PostgreSQL SELECT sorgusundan gelmesini garanti ediyoruz
        entityManager.clear();

        // WHEN: Veritabanından tekrar okunur
        Event loadedEvent = eventRepository.findById(persistedEvent.getId()).orElseThrow();

        // THEN: JSONB alanları kayıpsız Java nesnesine dönüştürülmüştür
        assertThat(loadedEvent.getEventDetails()).isNotNull();
        EventMetadataDto loadedMetadata = loadedEvent.getEventDetails();

        assertThat(loadedMetadata.getArtists()).containsExactly("Metallica", "Gojira");
        assertThat(loadedMetadata.getAgeRestriction()).isEqualTo(18);
        assertThat(loadedMetadata.getDoorsOpenTime()).isEqualTo("19:00");
        assertThat(loadedMetadata.getGuidelines()).containsExactly(
                "Profesyonel kamera sokulamaz",
                "Dışarıdan içecek getirilemez"
        );
        assertThat(loadedMetadata.getExtraAttributes())
                .containsEntry("stageName", "Main Stage")
                .containsEntry("soundSystem", "Dolby Atmos")
                .containsEntry("vipLounge", true);
    }

    @Test
    @DisplayName("GIVEN null EventMetadataDto WHEN persisted THEN handle null-safety without error")
    void shouldHandleNullEventMetadataDtoWithoutError() {
        Event event = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .venueName(venue.getName())
                .venueAddress(venue.getAddress())
                .name("Acoustic Solo Concert")
                .date(LocalDateTime.now().plusDays(20))
                .endDate(LocalDateTime.now().plusDays(20).plusHours(3))
                .status(EventStatus.DRAFT)
                .eventDetails(null)
                .build();

        Event persistedEvent = entityManager.persistAndFlush(event);
        entityManager.clear();

        Event loadedEvent = eventRepository.findById(persistedEvent.getId()).orElseThrow();

        assertThat(loadedEvent.getEventDetails()).isNull();
    }

    @Test
    @DisplayName("GIVEN partial EventMetadataDto WHEN persisted THEN serialize and deserialize correctly")
    void shouldPersistPartialEventMetadataDto() {
        EventMetadataDto partialMetadata = EventMetadataDto.builder()
                .artists(List.of("Fazıl Say"))
                .doorsOpenTime("20:00")
                .build();

        Event event = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .venueName(venue.getName())
                .name("Piano Recital")
                .date(LocalDateTime.now().plusDays(15))
                .endDate(LocalDateTime.now().plusDays(15).plusHours(2))
                .status(EventStatus.PUBLISHED)
                .eventDetails(partialMetadata)
                .build();

        Event persistedEvent = entityManager.persistAndFlush(event);
        entityManager.clear();

        Event loadedEvent = eventRepository.findById(persistedEvent.getId()).orElseThrow();

        assertThat(loadedEvent.getEventDetails()).isNotNull();
        assertThat(loadedEvent.getEventDetails().getArtists()).containsExactly("Fazıl Say");
        assertThat(loadedEvent.getEventDetails().getDoorsOpenTime()).isEqualTo("20:00");
        assertThat(loadedEvent.getEventDetails().getAgeRestriction()).isNull();
        assertThat(loadedEvent.getEventDetails().getGuidelines()).isNull();
        assertThat(loadedEvent.getEventDetails().getExtraAttributes()).isNull();
    }
}

