package com.eyyupcankat.ticketreservation.venue.mapper;

import com.eyyupcankat.ticketreservation.venue.dto.VenueCreateRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueResponseDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapResponseDto;
import com.eyyupcankat.ticketreservation.venue.entity.MongoVenueSeatMap;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

import java.util.List;

/**
 * MapStruct mapper for Venue entity and DTO conversions.
 */
@Mapper(
        componentModel = "spring",
        builder = @Builder(disableBuilder = true),
        unmappedTargetPolicy = ReportingPolicy.IGNORE
)
public interface VenueMapper {

    Venue toEntity(VenueCreateRequestDto dto);

    VenueResponseDto toResponseDto(Venue entity);

    List<VenueResponseDto> toResponseDtoList(List<Venue> entities);

    VenueSeatMapResponseDto toSeatMapResponseDto(MongoVenueSeatMap entity);
}
