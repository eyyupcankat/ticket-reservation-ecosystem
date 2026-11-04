package com.eyyupcankat.ticketreservation.common.entity;

import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Soft Delete Annotations Verification Tests")
class SoftDeleteAnnotationTest {

    private static Stream<Arguments> entityAndExpectedTableProvider() {
        return Stream.of(
                Arguments.of(User.class, "users"),
                Arguments.of(Venue.class, "venues"),
                Arguments.of(Event.class, "events")
        );
    }

    @ParameterizedTest(name = "Entity {0} should have @SQLDelete and @SQLRestriction configured for table {1}")
    @MethodSource("entityAndExpectedTableProvider")
    @DisplayName("Entities should have correct soft delete annotations")
    void entities_ShouldHaveSoftDeleteAnnotations(Class<?> entityClass, String expectedTable) {
        SQLDelete sqlDelete = entityClass.getAnnotation(SQLDelete.class);
        assertThat(sqlDelete)
                .as("Entity %s must be annotated with @SQLDelete", entityClass.getSimpleName())
                .isNotNull();
        assertThat(sqlDelete.sql())
                .isEqualTo(String.format("UPDATE %s SET is_deleted = true WHERE id = ?", expectedTable));

        SQLRestriction sqlRestriction = entityClass.getAnnotation(SQLRestriction.class);
        assertThat(sqlRestriction)
                .as("Entity %s must be annotated with @SQLRestriction", entityClass.getSimpleName())
                .isNotNull();
        assertThat(sqlRestriction.value())
                .isEqualTo("is_deleted = false");
    }
}
