package com.eyyupcankat.ticketreservation.payment.dto;

import com.eyyupcankat.ticketreservation.payment.enums.SubMerchantType;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Başarılı alt üye işyeri (Sub-Merchant KYC) kaydı sonrasında istemciye döndürülen
 * KVKK uyumlu yanıt DTO'sudur.
 *
 * <p>Ham TCKN, VKN ve IBAN değerleri yerine yalnızca maskelenmiş gösterimler döndürülür.
 *
 * @param subMerchantKey  Iyzico tarafından üretilen alt üye işyeri anahtarı
 * @param subMerchantType Kaydedilen alt üye işyeri tüzel kişilik tipi
 * @param identityMasked  Maskelenmiş TCKN/VKN değeri (örn. {@code *******1234})
 * @param ibanMasked      Maskelenmiş TR IBAN değeri (örn. {@code TR** **** **** **** **** **** 34})
 * @param isVerified      Organizatör hesabının KYC doğrulama durumu
 */
public record SubMerchantResponseDto(
        String subMerchantKey,
        SubMerchantType subMerchantType,
        String identityMasked,
        String ibanMasked,
        @JsonProperty("isVerified") boolean isVerified
) {
}
