package com.eyyupcankat.ticketreservation.user.repository;

import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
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
class UserRepositoryTest {

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private UserRepository userRepository;

    @Test
    @DisplayName("Should find user by email with case-insensitivity")
    void shouldFindByEmailIgnoreCase() {
        // Arrange
        User user = User.builder()
                .email("test.dev@example.com")
                .password("hashed_password_123")
                .role(Role.USER)
                .isVerified(true)
                .build();
        entityManager.persistAndFlush(user);
        entityManager.clear();

        // Act
        Optional<User> foundExact = userRepository.findByEmail("test.dev@example.com");
        Optional<User> foundUpper = userRepository.findByEmailIgnoreCase("TEST.DEV@EXAMPLE.COM");

        // Assert
        assertThat(foundExact).isPresent();
        assertThat(foundExact.get().getEmail()).isEqualTo("test.dev@example.com");
        assertThat(foundUpper).isPresent();
        assertThat(foundUpper.get().getId()).isEqualTo(user.getId());
    }

    @Test
    @DisplayName("Should verify user existence by email case-insensitively")
    void shouldCheckExistsByEmailIgnoreCase() {
        // Arrange
        User user = User.builder()
                .email("organizer@event.com")
                .password("secure_pass")
                .role(Role.ORGANIZER)
                .isVerified(false)
                .build();
        entityManager.persistAndFlush(user);
        entityManager.clear();

        // Act & Assert
        assertThat(userRepository.existsByEmailIgnoreCase("ORGANIZER@EVENT.COM")).isTrue();
        assertThat(userRepository.existsByEmailIgnoreCase("nonexistent@event.com")).isFalse();
    }

    @Test
    @DisplayName("Should filter users by Role with pagination")
    void shouldFindByRole() {
        // Arrange
        User admin = User.builder().email("admin@test.com").password("pass").role(Role.ADMIN).isVerified(true).build();
        User org1 = User.builder().email("org1@test.com").password("pass").role(Role.ORGANIZER).isVerified(true).build();
        User org2 = User.builder().email("org2@test.com").password("pass").role(Role.ORGANIZER).isVerified(false).build();

        entityManager.persist(admin);
        entityManager.persist(org1);
        entityManager.persist(org2);
        entityManager.flush();
        entityManager.clear();

        // Act
        Page<User> organizers = userRepository.findByRole(Role.ORGANIZER, PageRequest.of(0, 10));

        // Assert
        assertThat(organizers.getContent()).extracting(User::getEmail)
                .contains("org1@test.com", "org2@test.com")
                .doesNotContain("admin@test.com");
    }

    @Test
    @DisplayName("Should verify Soft Delete behavior: @SQLDelete marks is_deleted and @SQLRestriction excludes record")
    void shouldApplySoftDeleteCorrectly() {
        // Arrange
        User user = User.builder()
                .email("softdelete@example.com")
                .password("secret123")
                .role(Role.USER)
                .isVerified(true)
                .build();
        User persisted = entityManager.persistAndFlush(user);
        entityManager.clear();

        // Act - Trigger soft delete
        userRepository.delete(persisted);
        entityManager.flush();
        entityManager.clear();

        // Assert - JPA queries exclude soft-deleted entities due to @SQLRestriction("is_deleted = false")
        Optional<User> jpaResult = userRepository.findById(persisted.getId());
        assertThat(jpaResult).isEmpty();

        // Assert - Native SQL confirms record physically exists in DB with is_deleted = true
        Boolean isDeleted = (Boolean) entityManager.getEntityManager()
                .createNativeQuery("SELECT is_deleted FROM users WHERE id = :id")
                .setParameter("id", persisted.getId())
                .getSingleResult();
        assertThat(isDeleted).isTrue();
    }
}
