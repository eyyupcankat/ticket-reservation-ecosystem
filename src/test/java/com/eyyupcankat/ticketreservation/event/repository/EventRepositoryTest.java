package com.eyyupcankat.ticketreservation.event.repository;

import com.eyyupcankat.ticketreservation.event.dto.EventFilterRequestDto;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.specification.EventSpecification;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class EventRepositoryTest {

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private EventRepository eventRepository;

    private User organizer;
    private Venue venue;

    @BeforeEach
    void setUp() {
        organizer = User.builder()
                .email("organizer.event@example.com")
                .password("pass123")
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
    @DisplayName("Should find events by Status with pagination")
    void shouldFindByStatus() {
        // Arrange
        Event event1 = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .name("Rock Festival 2026")
                .date(LocalDateTime.now().plusDays(10))
                .endDate(LocalDateTime.now().plusDays(10).plusHours(3))
                .status(EventStatus.PUBLISHED)
                .build();

        Event event2 = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .name("Jazz Night 2026")
                .date(LocalDateTime.now().plusDays(20))
                .endDate(LocalDateTime.now().plusDays(20).plusHours(3))
                .status(EventStatus.DRAFT)
                .build();

        entityManager.persist(event1);
        entityManager.persist(event2);
        entityManager.flush();
        entityManager.clear();

        // Act
        Page<Event> publishedEvents = eventRepository.findByStatus(EventStatus.PUBLISHED, PageRequest.of(0, 10));

        // Assert
        assertThat(publishedEvents.getContent()).extracting(Event::getId)
                .contains(event1.getId())
                .doesNotContain(event2.getId());
    }

    @Test
    @DisplayName("Should find events by venueId")
    void shouldFindByVenueId() {
        // Arrange
        Event event = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .name("Electronic Dance Night")
                .date(LocalDateTime.now().plusDays(5))
                .endDate(LocalDateTime.now().plusDays(5).plusHours(3))
                .status(EventStatus.PUBLISHED)
                .build();
        entityManager.persistAndFlush(event);
        entityManager.clear();

        // Act
        List<Event> venueEvents = eventRepository.findByVenueId(venue.getId());

        // Assert
        assertThat(venueEvents).extracting(Event::getId).contains(event.getId());
    }

    @Test
    @DisplayName("Should filter events by date range and status")
    void shouldFindByDateBetweenAndStatus() {
        // Arrange
        LocalDateTime now = LocalDateTime.now();
        Event eventInRange = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .name("Mid-Month Concert")
                .date(now.plusDays(15))
                .endDate(now.plusDays(15).plusHours(3))
                .status(EventStatus.PUBLISHED)
                .build();

        Event eventOutRange = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .name("Far Future Festival")
                .date(now.plusDays(60))
                .endDate(now.plusDays(60).plusHours(3))
                .status(EventStatus.PUBLISHED)
                .build();

        entityManager.persist(eventInRange);
        entityManager.persist(eventOutRange);
        entityManager.flush();
        entityManager.clear();

        // Act
        Page<Event> result = eventRepository.findByDateBetweenAndStatus(
                now.plusDays(1),
                now.plusDays(30),
                EventStatus.PUBLISHED,
                PageRequest.of(0, 10)
        );

        // Assert
        assertThat(result.getContent()).extracting(Event::getId)
                .contains(eventInRange.getId())
                .doesNotContain(eventOutRange.getId());
    }

    @Test
    @DisplayName("Should verify Soft Delete on Event: @SQLDelete marks is_deleted and @SQLRestriction excludes record")
    void shouldApplySoftDeleteCorrectly() {
        // Arrange
        Event event = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .name("Cancelled Concert")
                .date(LocalDateTime.now().plusDays(3))
                .endDate(LocalDateTime.now().plusDays(3).plusHours(3))
                .status(EventStatus.CANCELLED)
                .build();
        Event persisted = entityManager.persistAndFlush(event);
        entityManager.clear();

        // Act
        eventRepository.delete(persisted);
        entityManager.flush();
        entityManager.clear();

        // Assert - JPA query returns empty
        Optional<Event> jpaResult = eventRepository.findById(persisted.getId());
        assertThat(jpaResult).isEmpty();

        // Assert - Native SQL verifies row still physically exists with is_deleted = true
        Boolean isDeleted = (Boolean) entityManager.getEntityManager()
                .createNativeQuery("SELECT is_deleted FROM events WHERE id = :id")
                .setParameter("id", persisted.getId())
                .getSingleResult();
        assertThat(isDeleted).isTrue();
    }

    // ─── EventSpecification Tests ───────────────────────────────────────────────

    @Test
    @DisplayName("Specification: Case-insensitive isim ve mekan adı ile filtreleme doğru çalışır")
    void shouldFilterEventsBySpecification_WithNameAndVenueNameCaseInsensitive() {
        // Arrange
        Event event1 = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .name("Metallica World Tour")
                .venueName("Vodafone Park")
                .date(LocalDateTime.now().plusDays(15))
                .endDate(LocalDateTime.now().plusDays(15).plusHours(3))
                .status(EventStatus.PUBLISHED)
                .isVerified(true)
                .build();

        Event event2 = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .name("Coldplay Music of Spheres")
                .venueName("Ataturk Olimpiyat")
                .date(LocalDateTime.now().plusDays(20))
                .endDate(LocalDateTime.now().plusDays(20).plusHours(3))
                .status(EventStatus.PUBLISHED)
                .isVerified(false)
                .build();

        entityManager.persist(event1);
        entityManager.persist(event2);
        entityManager.flush();
        entityManager.clear();

        EventFilterRequestDto filter = EventFilterRequestDto.builder()
                .name("metallica")
                .venueName("vodafone")
                .build();

        // Act
        Page<Event> result = eventRepository.findAll(EventSpecification.filterBy(filter), PageRequest.of(0, 10));

        // Assert
        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().get(0).getName()).isEqualTo("Metallica World Tour");
    }

    @Test
    @DisplayName("Specification: Tarih aralığı, onay durumu ve statü kombinasyonu ile filtreleme")
    void shouldFilterEventsBySpecification_WithDateRangeAndVerifiedAndStatus() {
        // Arrange
        LocalDateTime now = LocalDateTime.now();

        Event event1 = Event.builder()
                .userId(organizer.getId())
                .name("Jazz Festival Day 1")
                .date(now.plusDays(5))
                .endDate(now.plusDays(5).plusHours(3))
                .status(EventStatus.PUBLISHED)
                .isVerified(true)
                .build();

        Event event2 = Event.builder()
                .userId(organizer.getId())
                .name("Jazz Festival Day 2")
                .date(now.plusDays(25))
                .endDate(now.plusDays(25).plusHours(3))
                .status(EventStatus.PUBLISHED)
                .isVerified(false)
                .build();

        Event event3 = Event.builder()
                .userId(organizer.getId())
                .name("Draft Jazz Event")
                .date(now.plusDays(7))
                .endDate(now.plusDays(7).plusHours(3))
                .status(EventStatus.DRAFT)
                .isVerified(true)
                .build();

        entityManager.persist(event1);
        entityManager.persist(event2);
        entityManager.persist(event3);
        entityManager.flush();
        entityManager.clear();

        EventFilterRequestDto filter = EventFilterRequestDto.builder()
                .startDateFrom(now.plusDays(1))
                .startDateTo(now.plusDays(10))
                .status(EventStatus.PUBLISHED)
                .isVerified(true)
                .build();

        // Act
        Page<Event> result = eventRepository.findAll(EventSpecification.filterBy(filter), PageRequest.of(0, 10));

        // Assert
        assertThat(result.getContent()).extracting(Event::getId)
                .contains(event1.getId())
                .doesNotContain(event2.getId(), event3.getId());
    }

    @Test
    @DisplayName("Specification: Boş filtre verildiğinde tüm aktif etkinlikler döner")
    void shouldReturnAllActiveEventsWhenFilterIsEmpty() {
        // Arrange
        Event event1 = Event.builder()
                .userId(organizer.getId())
                .name("Event A")
                .date(LocalDateTime.now().plusDays(2))
                .endDate(LocalDateTime.now().plusDays(2).plusHours(3))
                .status(EventStatus.PUBLISHED)
                .build();

        Event event2 = Event.builder()
                .userId(organizer.getId())
                .name("Event B")
                .date(LocalDateTime.now().plusDays(4))
                .endDate(LocalDateTime.now().plusDays(4).plusHours(3))
                .status(EventStatus.DRAFT)
                .build();

        entityManager.persist(event1);
        entityManager.persist(event2);
        entityManager.flush();
        entityManager.clear();

        // Act
        Page<Event> result = eventRepository.findAll(EventSpecification.filterBy(null), PageRequest.of(0, 10));

        // Assert
        assertThat(result.getContent()).hasSizeGreaterThanOrEqualTo(2);
    }
}
