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
import java.util.UUID;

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
        String uniqueName = "Test Zorlu PSM " + UUID.randomUUID().toString().substring(0, 8);
        Venue venue = Venue.builder()
                .name(uniqueName)
                .city("Istanbul")
                .address("Levazim Mah. Besiktas")
                .build();
        entityManager.persistAndFlush(venue);
        entityManager.clear();

        // Act
        Optional<Venue> foundExact = venueRepository.findByName(uniqueName);
        Optional<Venue> foundLower = venueRepository.findByNameIgnoreCase(uniqueName.toLowerCase());

        // Assert
        assertThat(foundExact).isPresent();
        assertThat(foundExact.get().getName()).isEqualTo(uniqueName);
        assertThat(foundLower).isPresent();
        assertThat(foundLower.get().getId()).isEqualTo(venue.getId());
    }

    @Test
    @DisplayName("Should filter venues by city with case-insensitivity and pagination")
    void shouldFindByCityIgnoreCase() {
        // Arrange
        String uniqueCity = "TestCity_" + UUID.randomUUID().toString().substring(0, 8);
        Venue venue1 = Venue.builder().name("KucukCiftlik Park").city(uniqueCity).address("Macka").build();
        Venue venue2 = Venue.builder().name("CSO Ada").city("OtherCity").address("Sihhiye").build();
        entityManager.persist(venue1);
        entityManager.persist(venue2);
        entityManager.flush();
        entityManager.clear();

        // Act
        Page<Venue> venues = venueRepository.findByCityIgnoreCase(uniqueCity.toLowerCase(), PageRequest.of(0, 10));

        // Assert
        assertThat(venues.getContent()).extracting(Venue::getId).contains(venue1.getId());
        assertThat(venues.getContent()).extracting(Venue::getId).doesNotContain(venue2.getId());
    }

    @Test
    @DisplayName("Should search venue names containing keyword case-insensitively")
    void shouldFindByNameContainingIgnoreCase() {
        // Arrange
        String uniqueKeyword = "arena" + UUID.randomUUID().toString().substring(0, 8);
        String uniqueVenueName = "Unique Venue " + uniqueKeyword;
        Venue venue = Venue.builder().name(uniqueVenueName).city("Istanbul").address("Huzur Mah.").build();
        entityManager.persistAndFlush(venue);
        entityManager.clear();

        // Act
        Page<Venue> matches = venueRepository.findByNameContainingIgnoreCase(uniqueKeyword, PageRequest.of(0, 10));

        // Assert
        assertThat(matches.getContent()).extracting(Venue::getId).contains(venue.getId());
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

    @Test
    @DisplayName("Should find venues by name containing and city ignore case")
    void shouldFindByNameContainingAndCityIgnoreCase() {
        // Arrange
        String uniqueSuffix = UUID.randomUUID().toString().substring(0, 8);
        Venue venue = Venue.builder()
                .name("Harbiye Arena " + uniqueSuffix)
                .city("Istanbul")
                .address("Harbiye, Sisli")
                .build();
        entityManager.persistAndFlush(venue);
        entityManager.clear();

        // Act
        Page<Venue> result = venueRepository.findByNameContainingIgnoreCaseAndCityIgnoreCase(
                "arena", "istanbul", PageRequest.of(0, 10));

        // Assert
        assertThat(result.getContent()).anyMatch(v -> v.getName().contains(uniqueSuffix));
    }
}
