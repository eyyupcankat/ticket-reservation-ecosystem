package com.eyyupcankat.ticketreservation.payment.service;

import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantOnboardingRequestDto;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantResponseDto;

/**
 * Organizatörlerin Pazaryeri (Marketplace) alt üye işyeri (Sub-Merchant KYC) kayıt
 * süreçlerini yöneten servis arayüzüdür.
 *
 * <p><b>Mimari Rolü:</b>
 * Controller katmanı doğrudan implementasyona değil bu arayüze bağımlıdır (DIP).
 * Kimliği doğrulanmış organizatörün KYC başvurusunu ödeme sağlayıcısına iletir, hassas
 * verileri KVKK uyumlu şekilde maskeler ve organizatör hesabını doğrulanmış duruma getirir.
 */
public interface SubMerchantService {

    /**
     * Kimliği doğrulanmış organizatör için alt üye işyeri (Sub-Merchant) kaydı oluşturur.
     *
     * @param organizerEmail JWT / SecurityContext üzerinden gelen kimliği doğrulanmış e-posta
     * @param request        Doğrulanmış IBAN, TCKN/VKN ve işletme bilgilerini içeren istek DTO'su
     * @return Oluşturulan {@code subMerchantKey}, maskelenmiş KVKK alanları ve doğrulama durumu
     */
    SubMerchantResponseDto onboardSubMerchant(String organizerEmail, SubMerchantOnboardingRequestDto request);
}
