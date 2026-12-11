package com.eyyupcankat.ticketreservation.notification.kafka.dto;

import java.util.UUID;

/**
 * Bir etkinlikte olağandışı iade artışı (dolandırıcılık veya operasyonel risk sinyali) tespit
 * edildiğinde {@code refund-surge-alert} Kafka topic'ine yayınlanan uyarı yükünü temsil eden DTO kaydı.
 *
 * @param eventId          iade dalgası gözlemlenen etkinliğin kimliği
 * @param eventName        etkinliğin adı
 * @param organizerId      etkinlik organizatörünün kullanıcı kimliği
 * @param organizerEmail   uyarı veya inceleme bildirimi için organizatör e-posta adresi
 * @param totalSoldTickets etkinlik için satılan toplam bilet sayısı
 * @param refundedTickets  iade edilen bilet sayısı
 * @param refundRatio      iade oranı ({@code refundedTickets / totalSoldTickets})
 */
public record RefundSurgeAlertEventPayload(
        UUID eventId,
        String eventName,
        UUID organizerId,
        String organizerEmail,
        long totalSoldTickets,
        long refundedTickets,
        double refundRatio
) {
}
