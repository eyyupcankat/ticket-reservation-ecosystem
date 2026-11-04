package com.eyyupcankat.ticketreservation.event.mapper;

import com.eyyupcankat.ticketreservation.event.dto.EventCreateRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventResponseDto;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

import java.util.List;

/**
 * MapStruct mapper for Event entity and DTO conversions.
 */
@Mapper(
        componentModel = "spring",
        builder = @Builder(disableBuilder = true),
        unmappedTargetPolicy = ReportingPolicy.IGNORE
)
public interface EventMapper {

    Event toEntity(EventCreateRequestDto dto);

    EventResponseDto toResponseDto(Event entity);

    List<EventResponseDto> toResponseDtoList(List<Event> entities);
}
