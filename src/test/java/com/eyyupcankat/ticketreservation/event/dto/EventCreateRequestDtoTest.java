package com.eyyupcankat.ticketreservation.event.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("EventCreateRequestDto Validation Tests")
class EventCreateRequestDtoTest {

    private static Validator validator;

    @BeforeAll
    static void setUpValidator() {
        ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    private EventCreateRequestDto.EventCreateRequestDtoBuilder createValidBaseBuilder() {
        return EventCreateRequestDto.builder()
                .userId(UUID.randomUUID())
                .name("Summer Music Fest")
                .date(LocalDateTime.now().plusMonths(1));
    }

    @Test
    @DisplayName("Should pass validation when valid venueId is provided")
    void shouldPass_WhenVenueIdProvided() {
        EventCreateRequestDto dto = createValidBaseBuilder()
                .venueId(UUID.randomUUID())
                .build();

        Set<ConstraintViolation<EventCreateRequestDto>> violations = validator.validate(dto);

        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("Should fail validation when venueId is null")
    void shouldFail_WhenVenueIdIsNull() {
        EventCreateRequestDto dto = createValidBaseBuilder()
                .venueId(null)
                .build();

        Set<ConstraintViolation<EventCreateRequestDto>> violations = validator.validate(dto);

        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getMessage())
                .contains("Venue ID is required");
    }

    @Test
    @DisplayName("Should fail validation when name is blank")
    void shouldFail_WhenNameIsBlank() {
        EventCreateRequestDto dto = createValidBaseBuilder()
                .venueId(UUID.randomUUID())
                .name("")
                .build();

        Set<ConstraintViolation<EventCreateRequestDto>> violations = validator.validate(dto);

        assertThat(violations).hasSize(1);
    }

    @Test
    @DisplayName("Should fail validation when date is in the past")
    void shouldFail_WhenDateIsInPast() {
        EventCreateRequestDto dto = createValidBaseBuilder()
                .venueId(UUID.randomUUID())
                .date(LocalDateTime.now().minusDays(1))
                .build();

        Set<ConstraintViolation<EventCreateRequestDto>> violations = validator.validate(dto);

        assertThat(violations).hasSize(1);
    }
}
