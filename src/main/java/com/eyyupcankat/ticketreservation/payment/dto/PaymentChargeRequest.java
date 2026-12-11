package com.eyyupcankat.ticketreservation.payment.dto;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Harici ödeme geçidi (Payment Gateway - örn. Iyzico) üzerinden bilet satın alma (tahsilat)
 * işlemi başlatmak için kullanılan değişmez (immutable) istek DTO'sudur.
 *
 * <p><b>Mimari Rolü:</b>
 * Cüzdan/bakiye tutmadan doğrudan dış ödeme sağlayıcısına bağlanan "No Wallet" mimarisinde,
 * alan katmanı (domain/service) ile {@code PaymentClient} arasındaki sözleşmeyi tanımlar.
 * Pazaryeri (Marketplace) modelinde alt üye işyeri ({@code subMerchantKey}) ve organizatör
 * hak ediş tutarı ({@code subMerchantPrice}) bilgilerini de taşır.
 *
 * @param conversationId   İstek-yanıt eşleştirmesi ve idempotency/izlenebilirlik için benzersiz takip kimliği
 * @param ticketId         Ödemesi yapılan biletin benzersiz kimliği
 * @param buyerId          Ödemeyi gerçekleştiren alıcı kullanıcının benzersiz kimliği
 * @param amount           Alıcıdan tahsil edilecek toplam tutar
 * @param currency         Para birimi kodu (örn. {@code "TRY"}, {@code "USD"})
 * @param cardToken        PCI-DSS uyumluluğu gereği ham kart numarası yerine kullanılan ödeme/kart token'ı
 * @param subMerchantKey   Pazaryeri modelinde organizatörün ödeme sağlayıcısındaki alt üye işyeri anahtarı
 * @param subMerchantPrice Pazaryeri dağılımında alt üye işyerine (organizatöre) aktarılacak hak ediş tutarı
 */
public record PaymentChargeRequest(
        String conversationId,
        UUID ticketId,
        UUID buyerId,
        BigDecimal amount,
        String currency,
        String cardToken,
        String subMerchantKey,
        BigDecimal subMerchantPrice
) {
}
