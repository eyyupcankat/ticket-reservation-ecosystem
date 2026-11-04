package com.eyyupcankat.ticketreservation.ticket.mapper;

import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

import java.time.LocalDateTime;
import java.util.List;

/**
 * MapStruct mapper for Ticket entity and DTO conversions.
 */
@Mapper(
        componentModel = "spring",
        builder = @Builder(disableBuilder = true),
        unmappedTargetPolicy = ReportingPolicy.IGNORE
)
public interface TicketMapper {

    Ticket toEntity(TicketPurchaseRequestDto dto);

    TicketResponseDto toResponseDto(Ticket entity);

    List<TicketResponseDto> toResponseDtoList(List<Ticket> entities);

    @Mapping(target = "id", source = "entity.id")
    @Mapping(target = "userId", source = "entity.userId")
    @Mapping(target = "seatId", source = "entity.seatId")
    @Mapping(target = "eventId", source = "entity.eventId")
    @Mapping(target = "purchasePrice", source = "entity.purchasePrice")
    @Mapping(target = "qrCodeHash", source = "entity.qrCodeHash")
    @Mapping(target = "paymentTransId", source = "entity.paymentTransId")
    @Mapping(target = "status", source = "entity.status")
    @Mapping(target = "createdAt", source = "entity.createdAt")
    @Mapping(target = "updatedAt", source = "entity.updatedAt")
    @Mapping(target = "eventName", source = "eventName")
    @Mapping(target = "eventDate", source = "eventDate")
    @Mapping(target = "venueName", source = "venueName")
    @Mapping(target = "seatCode", source = "seatCode")
    TicketResponseDto toDetailedResponseDto(Ticket entity, String eventName, LocalDateTime eventDate, String venueName, String seatCode);
}
