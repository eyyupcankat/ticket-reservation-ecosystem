package com.eyyupcankat.ticketreservation.ticket.dto;

import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/**
 * Dinamik bilet arama ve filtreleme kriterlerini taşıyan DTO nesnesi.
 *
 * <p>Spring MVC query parametrelerini bu nesneye otomatik olarak bağlar:
 * {@code GET /api/v1/tickets?userId=...&eventId=...&status=COMPLETED&page=0&size=10}
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TicketFilterRequestDto {

    /**
     * Bilet sahibi kullanıcı UUID'si (opsiyonel).
     */
    private UUID userId;

    /**
     * Biletin ait olduğu etkinlik UUID'si (opsiyonel).
     */
    private UUID eventId;

    /**
     * Bilet yaşam döngüsü statüsü (PENDING, COMPLETED, CANCELLED, REFUND_PENDING, REFUNDED).
     */
    private TicketStatus status;
}

