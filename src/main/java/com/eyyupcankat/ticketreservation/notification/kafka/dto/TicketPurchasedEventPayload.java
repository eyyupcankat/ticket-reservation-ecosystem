package com.eyyupcankat.ticketreservation.notification.kafka.dto;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Bilet satın alma işlemi başarıyla tamamlandığında {@code ticket-purchased} Kafka topic'ine
 * yayınlanan olay yükünü (payload) temsil eden değişmez (immutable) DTO kaydı.
 *
 * @param ticketId      satın alınan biletin tekil kimliği
 * @param eventId       ilgili etkinliğin kimliği
 * @param seatId        satın alınan koltuğun kimliği
 * @param seatCode      kullanıcıya gösterilecek koltuk kodu (örn. {@code "A-12"})
 * @param eventName     etkinliğin adı
 * @param userEmail     bilet onay e-postasının gönderileceği kullanıcı adresi
 * @param purchasePrice ödenen bilet tutarı
 */
public record TicketPurchasedEventPayload(
        UUID ticketId,
        UUID eventId,
        UUID seatId,
        String seatCode,
        String eventName,
        String userEmail,
        BigDecimal purchasePrice
) {
}
