package com.eyyupcankat.ticketreservation.event.mapper;

import com.eyyupcankat.ticketreservation.event.dto.EventCreateRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventMetadataDto;
import com.eyyupcankat.ticketreservation.event.dto.EventResponseDto;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("EventMapper Unit Tests")
class EventMapperTest {

    private final EventMapper eventMapper = Mappers.getMapper(EventMapper.class);

    @Test
    @DisplayName("toEntity should map all dto fields to entity")
    void toEntity_ShouldMapFields() {
        UUID userId = UUID.randomUUID();
        UUID venueId = UUID.randomUUID();
        LocalDateTime eventDate = LocalDateTime.now().plusDays(10);

        EventMetadataDto metadata = EventMetadataDto.builder()
                .artists(List.of("Duman"))
                .ageRestriction(18)
                .build();

        EventCreateRequestDto dto = EventCreateRequestDto.builder()
                .userId(userId)
                .venueId(venueId)
                .name("Rock Festival")
                .date(eventDate)
                .eventDetails(metadata)
                .status(EventStatus.PUBLISHED)
                .build();

        Event entity = eventMapper.toEntity(dto);

        assertThat(entity).isNotNull();
        assertThat(entity.getUserId()).isEqualTo(userId);
        assertThat(entity.getVenueId()).isEqualTo(venueId);
        assertThat(entity.getName()).isEqualTo("Rock Festival");
        assertThat(entity.getDate()).isEqualTo(eventDate);
        assertThat(entity.getEventDetails()).isNotNull();
        assertThat(entity.getEventDetails().getArtists()).containsExactly("Duman");
        assertThat(entity.getEventDetails().getAgeRestriction()).isEqualTo(18);
        assertThat(entity.getStatus()).isEqualTo(EventStatus.PUBLISHED);
        assertThat(entity.getId()).isNull();
    }

    @Test
    @DisplayName("toResponseDto should map entity to response dto")
    void toResponseDto_ShouldMapFields() {
        UUID id = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime eventDate = now.plusDays(5);

        EventMetadataDto metadata = EventMetadataDto.builder()
                .artists(List.of("Miles Davis Tribute"))
                .doorsOpenTime("20:00")
                .build();

        Event entity = Event.builder()
                .userId(userId)
                .name("Jazz Night")
                .date(eventDate)
                .eventDetails(metadata)
                .isVerified(true)
                .status(EventStatus.PUBLISHED)
                .build();
        entity.setId(id);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);

        EventResponseDto responseDto = eventMapper.toResponseDto(entity);

        assertThat(responseDto).isNotNull();
        assertThat(responseDto.getId()).isEqualTo(id);
        assertThat(responseDto.getUserId()).isEqualTo(userId);
        assertThat(responseDto.getName()).isEqualTo("Jazz Night");
        assertThat(responseDto.getDate()).isEqualTo(eventDate);
        assertThat(responseDto.getEventDetails()).isNotNull();
        assertThat(responseDto.getEventDetails().getArtists()).containsExactly("Miles Davis Tribute");
        assertThat(responseDto.getEventDetails().getDoorsOpenTime()).isEqualTo("20:00");
        assertThat(responseDto.isVerified()).isTrue();
        assertThat(responseDto.getStatus()).isEqualTo(EventStatus.PUBLISHED);
        assertThat(responseDto.getCreatedAt()).isEqualTo(now);
        assertThat(responseDto.getUpdatedAt()).isEqualTo(now);
    }

    @Test
    @DisplayName("toResponseDtoList should map entity list to response dto list")
    void toResponseDtoList_ShouldMapList() {
        Event entity = Event.builder()
                .userId(UUID.randomUUID())
                .name("Concert")
                .date(LocalDateTime.now().plusDays(2))
                .status(EventStatus.PUBLISHED)
                .build();
        entity.setId(UUID.randomUUID());

        List<EventResponseDto> dtoList = eventMapper.toResponseDtoList(List.of(entity));

        assertThat(dtoList).hasSize(1);
        assertThat(dtoList.get(0).getName()).isEqualTo("Concert");
    }

    @Test
    @DisplayName("Null safety tests")
    void nullSafety_ShouldReturnNull() {
        assertThat(eventMapper.toEntity(null)).isNull();
        assertThat(eventMapper.toResponseDto(null)).isNull();
        assertThat(eventMapper.toResponseDtoList(null)).isNull();
    }
}
