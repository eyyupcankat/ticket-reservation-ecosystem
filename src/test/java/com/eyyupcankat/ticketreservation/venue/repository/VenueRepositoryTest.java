package com.eyyupcankat.ticketreservation.venue.repository;

import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class VenueRepositoryTest {

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private VenueRepository venueRepository;

    @Test
    @DisplayName("Should find venue by exact name and case-insensitive name")
    void shouldFindByNameAndCaseInsensitive() {
        // Arrange
        Venue venue = Venue.builder()
                .name("Zorlu PSM")
                .city("Istanbul")
                .address("Levazim Mah. Besiktas")
                .build();
        entityManager.persistAndFlush(venue);
        entityManager.clear();

        // Act
        Optional<Venue> foundExact = venueRepository.findByName("Zorlu PSM");
        Optional<Venue> foundLower = venueRepository.findByNameIgnoreCase("zorlu psm");

        // Assert
        assertThat(foundExact).isPresent();
        assertThat(foundExact.get().getName()).isEqualTo("Zorlu PSM");
        assertThat(foundLower).isPresent();
        assertThat(foundLower.get().getId()).isEqualTo(venue.getId());
    }

    @Test
    @DisplayName("Should filter venues by city with case-insensitivity and pagination")
    void shouldFindByCityIgnoreCase() {
        // Arrange
        Venue venue1 = Venue.builder().name("KucukCiftlik Park").city("Istanbul").address("Macka").build();
        Venue venue2 = Venue.builder().name("CSO Ada").city("Ankara").address("Sihhiye").build();
        entityManager.persist(venue1);
        entityManager.persist(venue2);
        entityManager.flush();
        entityManager.clear();

        // Act
        Page<Venue> istanbulVenues = venueRepository.findByCityIgnoreCase("ISTANBUL", PageRequest.of(0, 10));

        // Assert
        assertThat(istanbulVenues.getContent()).hasSize(1);
        assertThat(istanbulVenues.getContent().get(0).getName()).isEqualTo("KucukCiftlik Park");
    }

    @Test
    @DisplayName("Should search venue names containing keyword case-insensitively")
    void shouldFindByNameContainingIgnoreCase() {
        // Arrange
        Venue venue = Venue.builder().name("Volkswagen Arena").city("Istanbul").address("Huzur Mah.").build();
        entityManager.persistAndFlush(venue);
        entityManager.clear();

        // Act
        Page<Venue> matches = venueRepository.findByNameContainingIgnoreCase("arena", PageRequest.of(0, 10));

        // Assert
        assertThat(matches.getContent()).hasSize(1);
        assertThat(matches.getContent().get(0).getName()).isEqualTo("Volkswagen Arena");
    }

    @Test
    @DisplayName("Should verify Soft Delete on Venue: @SQLDelete marks is_deleted and @SQLRestriction excludes record")
    void shouldApplySoftDeleteCorrectly() {
        // Arrange
        Venue venue = Venue.builder()
                .name("Harbiye Cemil Topuzlu")
                .city("Istanbul")
                .address("Harbiye, Sisli")
                .build();
        Venue persisted = entityManager.persistAndFlush(venue);
        entityManager.clear();

        // Act
        venueRepository.delete(persisted);
        entityManager.flush();
        entityManager.clear();

        // Assert - Excluded by Hibernate @SQLRestriction
        assertThat(venueRepository.findById(persisted.getId())).isEmpty();

        // Assert - Row still exists in DB
        Boolean isDeleted = (Boolean) entityManager.getEntityManager()
                .createNativeQuery("SELECT is_deleted FROM venues WHERE id = :id")
                .setParameter("id", persisted.getId())
                .getSingleResult();
        assertThat(isDeleted).isTrue();
    }
}
