package com.eyyupcankat.ticketreservation.payment.dto;

import java.math.BigDecimal;

/**
 * Daha önce başarıyla tahsil edilmiş bir bilet ödemesinin tam veya kısmi iadesini (refund)
 * başlatmak için kullanılan değişmez (immutable) istek DTO'sudur.
 *
 * <p><b>Mimari Rolü:</b>
 * Etkinlik iptali veya bilet iade akışlarında {@code PaymentClient#refund} metoduna iletilir.
 * Sağlayıcı tarafındaki orijinal ödeme ve kalem kimliklerini ({@code paymentTransId},
 * {@code paymentItemTransId}) taşıyarak iadenin doğru işlemle eşleştirilmesini garanti eder.
 *
 * @param conversationId     İade isteğinin izlenebilirliği ve eşleştirilmesi için benzersiz takip kimliği
 * @param paymentTransId     İade edilecek orijinal ana ödeme işlem kimliği
 * @param paymentItemTransId İade edilecek pazaryeri kalem işlem kimliği (Iyzico {@code paymentTransactionId})
 * @param amount             İade edilecek tutar
 * @param currency           İade para birimi kodu (örn. {@code "TRY"})
 * @param reason             İadenin iş gerekçesi (örn. etkinlik iptali, kullanıcı talebi; denetim ve loglama için)
 */
public record PaymentRefundRequest(
        String conversationId,
        String paymentTransId,
        String paymentItemTransId,
        BigDecimal amount,
        String currency,
        String reason
) {
}
