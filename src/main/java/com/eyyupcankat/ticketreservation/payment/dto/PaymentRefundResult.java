package com.eyyupcankat.ticketreservation.payment.dto;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Ödeme geçidi üzerinden başarıyla tamamlanan bir iade ({@code refund}) işleminin
 * sonucunu taşıyan değişmez (immutable) yanıt DTO'sudur.
 *
 * <p><b>Mimari Rolü:</b>
 * İade işleminin sağlayıcı tarafında onaylandığını kanıtlayan işlem kimliğini ve iade tutarını
 * alan katmanına döndürür; böylece bilet/ödeme kayıtları tutarlı biçimde güncellenebilir.
 *
 * @param refundTransId  Ödeme sağlayıcısının iade işlemi için ürettiği benzersiz işlem kimliği
 * @param paymentTransId İadenin ilişkili olduğu orijinal ana ödeme işlem kimliği
 * @param refundedAmount Sağlayıcı tarafından onaylanan ve iade edilen tutar
 * @param processedAt    İade işleminin işlendiği UTC zaman damgası
 */
public record PaymentRefundResult(
        String refundTransId,
        String paymentTransId,
        BigDecimal refundedAmount,
        Instant processedAt
) {
}
