package com.eyyupcankat.ticketreservation.seat.mapper;

import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("SeatMapper Unit Tests")
class SeatMapperTest {

    private final SeatMapper seatMapper = Mappers.getMapper(SeatMapper.class);

    @Test
    @DisplayName("toResponseDto should map entity to response dto including optimistic locking version")
    void toResponseDto_ShouldMapFields() {
        UUID id = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID lockedBy = UUID.randomUUID();
        java.time.Instant lockExpiresAt = java.time.Instant.now().plusSeconds(600);

        Seat entity = Seat.builder()
                .eventId(eventId)
                .seatCode("A-12")
                .price(new BigDecimal("150.00"))
                .status(SeatStatus.AVAILABLE)
                .version(1L)
                .lockedBy(lockedBy)
                .lockExpiresAt(lockExpiresAt)
                .build();
        entity.setId(id);

        SeatResponseDto responseDto = seatMapper.toResponseDto(entity);

        assertThat(responseDto).isNotNull();
        assertThat(responseDto.getId()).isEqualTo(id);
        assertThat(responseDto.getEventId()).isEqualTo(eventId);
        assertThat(responseDto.getSeatCode()).isEqualTo("A-12");
        assertThat(responseDto.getPrice()).isEqualByComparingTo("150.00");
        assertThat(responseDto.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
        assertThat(responseDto.getVersion()).isEqualTo(1L);
        assertThat(responseDto.getLockedBy()).isEqualTo(lockedBy);
        assertThat(responseDto.getLockExpiresAt()).isEqualTo(lockExpiresAt);
    }

    @Test
    @DisplayName("toResponseDtoList should map entity list to response dto list")
    void toResponseDtoList_ShouldMapList() {
        Seat entity = Seat.builder()
                .eventId(UUID.randomUUID())
                .seatCode("B-1")
                .price(new BigDecimal("200.00"))
                .status(SeatStatus.AVAILABLE)
                .build();
        entity.setId(UUID.randomUUID());

        List<SeatResponseDto> dtoList = seatMapper.toResponseDtoList(List.of(entity));

        assertThat(dtoList).hasSize(1);
        assertThat(dtoList.get(0).getSeatCode()).isEqualTo("B-1");
    }

    @Test
    @DisplayName("Null safety tests")
    void nullSafety_ShouldReturnNull() {
        assertThat(seatMapper.toResponseDto(null)).isNull();
        assertThat(seatMapper.toResponseDtoList(null)).isNull();
    }
}
