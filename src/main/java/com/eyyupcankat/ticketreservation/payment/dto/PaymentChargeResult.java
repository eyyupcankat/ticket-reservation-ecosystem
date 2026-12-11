package com.eyyupcankat.ticketreservation.payment.dto;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Ödeme geçidi üzerinden başarıyla tamamlanan bir tahsilat ({@code charge}) işleminin
 * sonucunu taşıyan değişmez (immutable) yanıt DTO'sudur.
 *
 * <p><b>Mimari Rolü:</b>
 * Başarılı ödeme sonrası sağlayıcıdan dönen işlem kimliklerini ({@code paymentTransId} ve
 * {@code paymentItemTransId}) üst katmana iletir. Bu kimlikler daha sonraki iade ({@code refund})
 * ve emanet/escrow onay ({@code approveEscrow}) akışlarında zorunlu referans olarak saklanır.
 *
 * @param paymentTransId     Ödeme sağlayıcısının ürettiği ana ödeme işlem kimliği (Iyzico {@code paymentId})
 * @param paymentItemTransId Pazaryeri kırılımındaki kalem işlem kimliği (Iyzico {@code paymentTransactionId};
 *                           iade ve escrow onayı için kullanılır)
 * @param paidAmount         Sağlayıcı tarafından onaylanan ve fiilen tahsil edilen tutar
 * @param currency           Tahsilatın gerçekleştirildiği para birimi (örn. {@code "TRY"})
 * @param processedAt        Ödemenin işlendiği UTC zaman damgası
 */
public record PaymentChargeResult(
        String paymentTransId,
        String paymentItemTransId,
        BigDecimal paidAmount,
        String currency,
        Instant processedAt
) {
}
