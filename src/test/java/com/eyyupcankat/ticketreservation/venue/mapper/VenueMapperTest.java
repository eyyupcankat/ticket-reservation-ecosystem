package com.eyyupcankat.ticketreservation.venue.mapper;

import com.eyyupcankat.ticketreservation.venue.dto.VenueCreateRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueResponseDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapResponseDto;
import com.eyyupcankat.ticketreservation.venue.entity.MongoVenueSeatMap;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("VenueMapper Unit Tests")
class VenueMapperTest {

    private final VenueMapper venueMapper = Mappers.getMapper(VenueMapper.class);

    @Test
    @DisplayName("toEntity should map all dto fields to entity")
    void toEntity_ShouldMapFields() {
        VenueCreateRequestDto dto = VenueCreateRequestDto.builder()
                .name("Zorlu PSM")
                .city("Istanbul")
                .address("Besiktas, Levazim Mah.")
                .build();

        Venue entity = venueMapper.toEntity(dto);

        assertThat(entity).isNotNull();
        assertThat(entity.getName()).isEqualTo("Zorlu PSM");
        assertThat(entity.getCity()).isEqualTo("Istanbul");
        assertThat(entity.getAddress()).isEqualTo("Besiktas, Levazim Mah.");
        assertThat(entity.getId()).isNull();
    }

    @Test
    @DisplayName("toResponseDto should map entity to response dto")
    void toResponseDto_ShouldMapFields() {
        UUID id = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        Venue entity = Venue.builder()
                .name("KucukCiftlik Park")
                .city("Istanbul")
                .address("Macka")
                .build();
        entity.setId(id);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);

        VenueResponseDto responseDto = venueMapper.toResponseDto(entity);

        assertThat(responseDto).isNotNull();
        assertThat(responseDto.getId()).isEqualTo(id);
        assertThat(responseDto.getName()).isEqualTo("KucukCiftlik Park");
        assertThat(responseDto.getCity()).isEqualTo("Istanbul");
        assertThat(responseDto.getAddress()).isEqualTo("Macka");
        assertThat(responseDto.getCreatedAt()).isEqualTo(now);
        assertThat(responseDto.getUpdatedAt()).isEqualTo(now);
    }

    @Test
    @DisplayName("toResponseDtoList should map entity list to response dto list")
    void toResponseDtoList_ShouldMapList() {
        Venue entity = Venue.builder()
                .name("Harbiye")
                .city("Istanbul")
                .address("Sisli")
                .build();
        entity.setId(UUID.randomUUID());

        List<VenueResponseDto> dtoList = venueMapper.toResponseDtoList(List.of(entity));

        assertThat(dtoList).hasSize(1);
        assertThat(dtoList.get(0).getName()).isEqualTo("Harbiye");
    }

    @Test
    @DisplayName("toSeatMapResponseDto should map MongoVenueSeatMap to VenueSeatMapResponseDto")
    void toSeatMapResponseDto_ShouldMapFields() {
        UUID venueId = UUID.randomUUID();
        String layoutJson = "{\"seats\":[{\"id\":\"A1\",\"status\":\"AVAILABLE\"}]}";
        MongoVenueSeatMap entity = MongoVenueSeatMap.builder()
                .id("mongo-id-123")
                .venueId(venueId)
                .layoutJson(layoutJson)
                .build();

        com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapResponseDto dto =
                venueMapper.toSeatMapResponseDto(entity);

        assertThat(dto).isNotNull();
        assertThat(dto.getVenueId()).isEqualTo(venueId);
        assertThat(dto.getLayoutJson()).isEqualTo(layoutJson);
    }

    @Test
    @DisplayName("Null safety tests")
    void nullSafety_ShouldReturnNull() {
        assertThat(venueMapper.toEntity(null)).isNull();
        assertThat(venueMapper.toResponseDto(null)).isNull();
        assertThat(venueMapper.toResponseDtoList(null)).isNull();
        assertThat(venueMapper.toSeatMapResponseDto(null)).isNull();
    }
}
