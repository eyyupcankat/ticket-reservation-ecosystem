package com.eyyupcankat.ticketreservation.notification.kafka.dto;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Kullanıcı veya yönetici tarafından bilet iade talebi başlatıldığında Transactional Outbox üzerinden
 * {@code ticket-refund-requested} Kafka topic'ine yayınlanan olay yükünü (payload) temsil eden
 * değişmez (immutable) DTO kaydı.
 *
 * <p><b>Mimarideki Rolü ve Akış:</b>
 * <ul>
 *   <li>Senkron HTTP isteği sırasında harici ödeme geçidine (Iyzico) doğrudan çağrı yapılmaması için
 *       bilet durumu {@code REFUND_PENDING} olarak işaretlenir ve bu olay yükü aynı veritabanı
 *       transaction'ı içinde {@code outbox_events} tablosuna yazılır.</li>
 *   <li>Tüketici (consumer) bu olayı aldığında ödeme geçidinden iade işlemini idempotent biçimde
 *       gerçekleştirir, bilet ve koltuk durumlarını günceller.</li>
 * </ul>
 *
 * @param ticketId           iade talep edilen biletin tekil UUID kimliği
 * @param seatId             iade sonrasında serbest bırakılacak koltuğun UUID kimliği
 * @param eventId            biletin ait olduğu etkinliğin UUID kimliği
 * @param userId             bilet sahibi kullanıcının UUID kimliği
 * @param paymentTransId     Iyzico ana ödeme işlem kimliği ({@code paymentId})
 * @param paymentItemTransId Iyzico pazaryeri kalem işlem kimliği ({@code paymentTransactionId})
 * @param refundAmount       iade edilecek tutar
 * @param currency           iade para birimi kodu (örn. {@code "TRY"})
 * @param reason             isteğe bağlı iade gerekçesi ({@code null} olabilir)
 */
public record TicketRefundRequestedEventPayload(
        UUID ticketId,
        UUID seatId,
        UUID eventId,
        UUID userId,
        String paymentTransId,
        String paymentItemTransId,
        BigDecimal refundAmount,
        String currency,
        String reason
) {
}
