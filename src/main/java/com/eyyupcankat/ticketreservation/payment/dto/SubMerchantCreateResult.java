package com.eyyupcankat.ticketreservation.payment.dto;

import java.time.Instant;

/**
 * Harici ödeme sağlayıcısı üzerinden alt üye işyeri (Sub-Merchant) oluşturma işleminin
 * başarılı sonucunu taşıyan değişmez (immutable) DTO'dur.
 *
 * @param subMerchantKey Sağlayıcı (Iyzico) tarafından üretilen alt üye işyeri anahtarı
 * @param processedAt    Kaydın tamamlandığı UTC zaman damgası
 */
public record SubMerchantCreateResult(
        String subMerchantKey,
        Instant processedAt
) {
}
