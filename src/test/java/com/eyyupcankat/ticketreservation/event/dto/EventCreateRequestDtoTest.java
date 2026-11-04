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
    @DisplayName("Should pass validation when ad-hoc venue name and address are provided")
    void shouldPass_WhenAdHocVenueProvided() {
        EventCreateRequestDto dto = createValidBaseBuilder()
                .venueName("Kadıköy Sahne")
                .venueAddress("Caferağa Mah. No:10")
                .build();

        Set<ConstraintViolation<EventCreateRequestDto>> violations = validator.validate(dto);

        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("Should fail validation when all venue fields are empty")
    void shouldFail_WhenAllVenueFieldsEmpty() {
        EventCreateRequestDto dto = createValidBaseBuilder().build();

        Set<ConstraintViolation<EventCreateRequestDto>> violations = validator.validate(dto);

        assertThat(violations).hasSize(1);
        assertThat(violations.iterator().next().getMessage())
                .contains("Either venueId or both venueName and venueAddress must be provided");
    }

    @Test
    @DisplayName("Should fail validation when only venueName is provided without venueAddress")
    void shouldFail_WhenOnlyVenueNameProvided() {
        EventCreateRequestDto dto = createValidBaseBuilder()
                .venueName("Incomplete Venue")
                .build();

        Set<ConstraintViolation<EventCreateRequestDto>> violations = validator.validate(dto);

        assertThat(violations).hasSize(1);
    }
}
