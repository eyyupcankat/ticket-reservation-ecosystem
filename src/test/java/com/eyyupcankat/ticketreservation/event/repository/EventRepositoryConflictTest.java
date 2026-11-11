package com.eyyupcankat.ticketreservation.event.repository;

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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Mekan zaman çakışması (Zero-Admin Venue Scheduling Conflict Engine) JPQL sorgusu (@DataJpaTest).
 *
 * <p>Matematiksel Aralık Kesişimi Kuralı (Allen's Interval Algebra):
 * İki etkinlik aralığı [date, endDate) ve [newStart, newEnd) ancak ve ancak
 * {@code date < newEnd AND endDate > newStart} durumunda çakışır.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DisplayName("EventRepository Scheduling Interval Overlap Tests")
class EventRepositoryConflictTest {

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private EventRepository eventRepository;

    private User organizer;
    private Venue venue;
    private Event existingEvent;

    // Sabit referans zamanı: 2026-10-15 18:00 - 22:00
    private final LocalDateTime existingStart = LocalDateTime.of(2026, 10, 15, 18, 0);
    private final LocalDateTime existingEnd = LocalDateTime.of(2026, 10, 15, 22, 0);

    @BeforeEach
    void setUp() {
        organizer = User.builder()
                .email("conflict.organizer@example.com")
                .password("hash123")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .build();
        entityManager.persist(organizer);

        venue = Venue.builder()
                .name("Zorlu PSM Main Stage")
                .city("Istanbul")
                .address("Besiktas, Istanbul")
                .build();
        entityManager.persist(venue);

        existingEvent = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .venueName(venue.getName())
                .name("Existing Rock Concert")
                .date(existingStart)
                .endDate(existingEnd)
                .status(EventStatus.PUBLISHED)
                .build();
        entityManager.persist(existingEvent);

        entityManager.flush();
    }

    @Test
    @DisplayName("Senaryo 1: Tam üst üste binen etkinlikler (18:00 - 22:00) -> Çakışma VAR (true)")
    void shouldDetectConflictWhenExactSameInterval() {
        boolean hasConflict = eventRepository.existsConflictingEvents(
                venue.getId(),
                existingStart,
                existingEnd,
                null
        );

        assertThat(hasConflict).isTrue();
    }

    @Test
    @DisplayName("Senaryo 2: Yeni etkinlik eskisinin içinde başlıyor (19:00 - 21:00) -> Çakışma VAR (true)")
    void shouldDetectConflictWhenNewEventStartsInsideExisting() {
        LocalDateTime newStart = LocalDateTime.of(2026, 10, 15, 19, 0);
        LocalDateTime newEnd = LocalDateTime.of(2026, 10, 15, 21, 0);

        boolean hasConflict = eventRepository.existsConflictingEvents(
                venue.getId(),
                newStart,
                newEnd,
                null
        );

        assertThat(hasConflict).isTrue();
    }

    @Test
    @DisplayName("Senaryo 3: Yeni etkinlik eskisini kapsıyor (17:00 - 23:00) -> Çakışma VAR (true)")
    void shouldDetectConflictWhenNewEventEnvelopsExisting() {
        LocalDateTime newStart = LocalDateTime.of(2026, 10, 15, 17, 0);
        LocalDateTime newEnd = LocalDateTime.of(2026, 10, 15, 23, 0);

        boolean hasConflict = eventRepository.existsConflictingEvents(
                venue.getId(),
                newStart,
                newEnd,
                null
        );

        assertThat(hasConflict).isTrue();
    }

    @Test
    @DisplayName("Senaryo 4: Sınır Durumu - Biri bittiği dakika diğeri başlıyor (22:00 - 01:00) -> İZİN VERİLİR (false)")
    void shouldAllowWhenNewEventStartsExactlyWhenExistingEnds() {
        // Mevcut etkinlik 22:00'da bitiyor, yeni etkinlik tam 22:00'da başlıyor
        LocalDateTime newStart = LocalDateTime.of(2026, 10, 15, 22, 0);
        LocalDateTime newEnd = LocalDateTime.of(2026, 10, 16, 1, 0);

        boolean hasConflict = eventRepository.existsConflictingEvents(
                venue.getId(),
                newStart,
                newEnd,
                null
        );

        assertThat(hasConflict).isFalse();
    }

    @Test
    @DisplayName("Senaryo 4b: Sınır Durumu - Yeni etkinlik bittiği dakika eskisi başlıyor (15:00 - 18:00) -> İZİN VERİLİR (false)")
    void shouldAllowWhenNewEventEndsExactlyWhenExistingStarts() {
        LocalDateTime newStart = LocalDateTime.of(2026, 10, 15, 15, 0);
        LocalDateTime newEnd = LocalDateTime.of(2026, 10, 15, 18, 0);

        boolean hasConflict = eventRepository.existsConflictingEvents(
                venue.getId(),
                newStart,
                newEnd,
                null
        );

        assertThat(hasConflict).isFalse();
    }

    @Test
    @DisplayName("Senaryo 5: İptal edilmiş (CANCELLED) etkinlik ile çakışma -> İZİN VERİLİR (false)")
    void shouldAllowWhenConflictingEventIsCancelled() {
        existingEvent.setStatus(EventStatus.CANCELLED);
        entityManager.persistAndFlush(existingEvent);

        boolean hasConflict = eventRepository.existsConflictingEvents(
                venue.getId(),
                existingStart,
                existingEnd,
                null
        );

        assertThat(hasConflict).isFalse();
    }

    @Test
    @DisplayName("Senaryo 6: Güncelleme anında kendisini hariç tutma (excludeEventId) -> İZİN VERİLİR (false)")
    void shouldIgnoreSelfWhenExcludeEventIdProvided() {
        boolean hasConflict = eventRepository.existsConflictingEvents(
                venue.getId(),
                existingStart,
                existingEnd,
                existingEvent.getId() // Kendi ID'si hariç tutuluyor
        );

        assertThat(hasConflict).isFalse();
    }
}

