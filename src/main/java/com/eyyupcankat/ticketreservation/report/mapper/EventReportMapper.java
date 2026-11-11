package com.eyyupcankat.ticketreservation.report.mapper;

import com.eyyupcankat.ticketreservation.report.dto.EventReportCreateRequestDto;
import com.eyyupcankat.ticketreservation.report.dto.EventReportResponseDto;
import com.eyyupcankat.ticketreservation.report.entity.EventReport;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

/**
 * EventReport entity ve DTO'ları arasında tip güvenli dönüşüm sağlayan MapStruct arayüzü.
 */
@Mapper(
        componentModel = "spring",
        builder = @Builder(disableBuilder = true),
        unmappedTargetPolicy = ReportingPolicy.IGNORE
)
public interface EventReportMapper {

    EventReport toEntity(EventReportCreateRequestDto dto);

    EventReportResponseDto toResponseDto(EventReport entity);
}
