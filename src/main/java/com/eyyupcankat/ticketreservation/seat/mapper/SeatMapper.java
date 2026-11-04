package com.eyyupcankat.ticketreservation.seat.mapper;

import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

import java.util.List;

/**
 * MapStruct mapper for Seat entity and DTO conversions.
 */
@Mapper(
        componentModel = "spring",
        builder = @Builder(disableBuilder = true),
        unmappedTargetPolicy = ReportingPolicy.IGNORE
)
public interface SeatMapper {

    SeatResponseDto toResponseDto(Seat entity);

    List<SeatResponseDto> toResponseDtoList(List<Seat> entities);
}
