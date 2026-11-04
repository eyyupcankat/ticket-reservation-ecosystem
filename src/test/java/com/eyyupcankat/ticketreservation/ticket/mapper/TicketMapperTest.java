package com.eyyupcankat.ticketreservation.ticket.mapper;

import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("TicketMapper Unit Tests")
class TicketMapperTest {

    private final TicketMapper ticketMapper = Mappers.getMapper(TicketMapper.class);

    @Test
    @DisplayName("toEntity should map purchase request dto to entity without client price")
    void toEntity_ShouldMapFields() {
        UUID userId = UUID.randomUUID();
        UUID seatId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();

        TicketPurchaseRequestDto dto = TicketPurchaseRequestDto.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .build();

        Ticket entity = ticketMapper.toEntity(dto);

        assertThat(entity).isNotNull();
        assertThat(entity.getUserId()).isEqualTo(userId);
        assertThat(entity.getSeatId()).isEqualTo(seatId);
        assertThat(entity.getEventId()).isEqualTo(eventId);
        assertThat(entity.getPurchasePrice()).isNull();
        assertThat(entity.getId()).isNull();
    }

    @Test
    @DisplayName("toResponseDto should map ticket entity to response dto")
    void toResponseDto_ShouldMapFields() {
        UUID id = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID seatId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        Ticket entity = Ticket.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .purchasePrice(new BigDecimal("300.00"))
                .qrCodeHash("hash-qr-123")
                .paymentTransId("iyzico-trans-999")
                .status(TicketStatus.COMPLETED)
                .build();
        entity.setId(id);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);

        TicketResponseDto responseDto = ticketMapper.toResponseDto(entity);

        assertThat(responseDto).isNotNull();
        assertThat(responseDto.getId()).isEqualTo(id);
        assertThat(responseDto.getUserId()).isEqualTo(userId);
        assertThat(responseDto.getSeatId()).isEqualTo(seatId);
        assertThat(responseDto.getEventId()).isEqualTo(eventId);
        assertThat(responseDto.getPurchasePrice()).isEqualByComparingTo("300.00");
        assertThat(responseDto.getQrCodeHash()).isEqualTo("hash-qr-123");
        assertThat(responseDto.getPaymentTransId()).isEqualTo("iyzico-trans-999");
        assertThat(responseDto.getStatus()).isEqualTo(TicketStatus.COMPLETED);
        assertThat(responseDto.getCreatedAt()).isEqualTo(now);
        assertThat(responseDto.getUpdatedAt()).isEqualTo(now);
    }

    @Test
    @DisplayName("toDetailedResponseDto should map entity and composite display details")
    void toDetailedResponseDto_ShouldMapCompositeFields() {
        UUID id = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID seatId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        LocalDateTime eventDate = LocalDateTime.now().plusWeeks(1);

        Ticket entity = Ticket.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .purchasePrice(new BigDecimal("450.00"))
                .qrCodeHash("qr-xyz-987")
                .status(TicketStatus.COMPLETED)
                .build();
        entity.setId(id);

        TicketResponseDto responseDto = ticketMapper.toDetailedResponseDto(
                entity, "Jazz Festival", eventDate, "Zorlu PSM", "VIP-1"
        );

        assertThat(responseDto).isNotNull();
        assertThat(responseDto.getId()).isEqualTo(id);
        assertThat(responseDto.getEventName()).isEqualTo("Jazz Festival");
        assertThat(responseDto.getEventDate()).isEqualTo(eventDate);
        assertThat(responseDto.getVenueName()).isEqualTo("Zorlu PSM");
        assertThat(responseDto.getSeatCode()).isEqualTo("VIP-1");
        assertThat(responseDto.getPurchasePrice()).isEqualByComparingTo("450.00");
    }

    @Test
    @DisplayName("toResponseDtoList should map entity list to response dto list")
    void toResponseDtoList_ShouldMapList() {
        Ticket entity = Ticket.builder()
                .userId(UUID.randomUUID())
                .seatId(UUID.randomUUID())
                .eventId(UUID.randomUUID())
                .purchasePrice(new BigDecimal("150.00"))
                .qrCodeHash("hash-1")
                .status(TicketStatus.COMPLETED)
                .build();
        entity.setId(UUID.randomUUID());

        List<TicketResponseDto> dtoList = ticketMapper.toResponseDtoList(List.of(entity));

        assertThat(dtoList).hasSize(1);
        assertThat(dtoList.get(0).getQrCodeHash()).isEqualTo("hash-1");
    }

    @Test
    @DisplayName("Null safety tests")
    void nullSafety_ShouldReturnNull() {
        assertThat(ticketMapper.toEntity(null)).isNull();
        assertThat(ticketMapper.toResponseDto(null)).isNull();
        assertThat(ticketMapper.toResponseDtoList(null)).isNull();
        assertThat(ticketMapper.toDetailedResponseDto(null, null, null, null, null)).isNull();
    }
}
