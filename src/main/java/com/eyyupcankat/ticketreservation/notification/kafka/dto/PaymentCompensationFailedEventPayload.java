package com.eyyupcankat.ticketreservation.notification.kafka.dto;

import java.util.UUID;

/**
 * Ödeme sonrası bilet/koltuk kesinleştirme başarısız olduğunda başlatılan telafi (Saga compensation)
 * iade işlemi de başarısız olursa {@code payment-compensation-failed} Kafka topic'ine yayınlanan
 * kritik hata yükünü temsil eden DTO kaydı.
 *
 * @param ticketId       ilgili biletin kimliği
 * @param seatId         ilgili koltuğun kimliği
 * @param userId         ödemeyi gerçekleştiren kullanıcının kimliği
 * @param paymentTransId ödeme sağlayıcısı (Iyzico) işlem kimliği
 * @param reason         telafi iadesinin başarısız olma nedeni
 */
public record PaymentCompensationFailedEventPayload(
        UUID ticketId,
        UUID seatId,
        UUID userId,
        String paymentTransId,
        String reason
) {
}
