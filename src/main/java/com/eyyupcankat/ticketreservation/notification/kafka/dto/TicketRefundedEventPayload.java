package com.eyyupcankat.ticketreservation.notification.kafka.dto;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Bilet iade işlemi başarıyla sonuçlandığında {@code ticket-refunded} Kafka topic'ine
 * yayınlanan olay yükünü (payload) temsil eden değişmez (immutable) DTO kaydı.
 *
 * @param ticketId     iade edilen biletin tekil kimliği
 * @param eventId      ilgili etkinliğin kimliği
 * @param eventName    etkinliğin adı
 * @param userEmail    iade bilgilendirme e-postasının gönderileceği kullanıcı adresi
 * @param refundAmount kullanıcıya iade edilen tutar
 */
public record TicketRefundedEventPayload(
        UUID ticketId,
        UUID eventId,
        String eventName,
        String userEmail,
        BigDecimal refundAmount
) {
}
