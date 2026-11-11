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
        LocalDateTime start = LocalDateTime.now().plusMonths(1);
        return EventCreateRequestDto.builder()
                .userId(UUID.randomUUID())
                .name("Summer Music Fest")
                .date(start)
                .endDate(start.plusHours(3));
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
        assertThat(violations.iterator().next().getMessage())
                .contains("Event name cannot be blank");
    }

    @Test
    @DisplayName("Should fail validation when date is in the past")
    void shouldFail_WhenDateIsInPast() {
        LocalDateTime past = LocalDateTime.now().minusDays(1);
        EventCreateRequestDto dto = createValidBaseBuilder()
                .venueId(UUID.randomUUID())
                .date(past)
                .endDate(LocalDateTime.now().plusDays(1))
                .build();

        Set<ConstraintViolation<EventCreateRequestDto>> violations = validator.validate(dto);

        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getMessage())
                .contains("Event date must be in the future");
    }

    @Test
    @DisplayName("Should fail validation when endDate is null")
    void shouldFail_WhenEndDateIsNull() {
        EventCreateRequestDto dto = createValidBaseBuilder()
                .venueId(UUID.randomUUID())
                .endDate(null)
                .build();

        Set<ConstraintViolation<EventCreateRequestDto>> violations = validator.validate(dto);

        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getMessage())
                .contains("Event end date is required");
    }

    @Test
    @DisplayName("Should fail validation when endDate is before startDate")
    void shouldFail_WhenEndDateIsBeforeStartDate() {
        LocalDateTime start = LocalDateTime.now().plusDays(5);
        EventCreateRequestDto dto = createValidBaseBuilder()
                .venueId(UUID.randomUUID())
                .date(start)
                .endDate(start.minusHours(1))
                .build();

        Set<ConstraintViolation<EventCreateRequestDto>> violations = validator.validate(dto);

        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getMessage())
                .contains("Event end date must be after event start date");
    }
}
