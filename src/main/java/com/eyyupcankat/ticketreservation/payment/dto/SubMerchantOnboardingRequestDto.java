package com.eyyupcankat.ticketreservation.payment.dto;

import com.eyyupcankat.ticketreservation.payment.enums.SubMerchantType;
import com.eyyupcankat.ticketreservation.payment.validation.ValidSubMerchantOnboarding;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Organizatörün Pazaryeri (Marketplace) alt üye işyeri (Sub-Merchant KYC) kaydı için
 * gönderdiği istek DTO'sudur.
 *
 * <p><b>Güvenlik &amp; KVKK Notu:</b>
 * Bu DTO içerisindeki ham {@code iban}, {@code tckn} ve {@code vkn} alanları yalnızca
 * {@link ValidSubMerchantOnboarding} doğrulaması ve Iyzico API çağrısı süresince bellekte
 * tutulur; veritabanına veya loglara hiçbir zaman açık metin olarak yazılmaz.
 *
 * @param subMerchantType Alt üye işyeri tüzel kişilik tipi ({@code PERSONAL}, {@code PRIVATE_COMPANY},
 *                        {@code LIMITED_OR_JOINT_STOCK_COMPANY})
 * @param iban            Organizatörün hak ediş ödemelerini alacağı TR IBAN numarası
 * @param tckn            {@code PERSONAL} ve {@code PRIVATE_COMPANY} tipleri için 11 haneli TCKN
 * @param vkn             {@code LIMITED_OR_JOINT_STOCK_COMPANY} tipi için 10 haneli VKN
 * @param contactName     Yetkili kişi adı ve soyadı
 * @param address         Yasal tebligat / işletme adresi
 * @param companyName     Şirket veya ticari unvan (şirket tiplerinde kullanılır)
 * @param email           Alt üye işyeri iletişim e-posta adresi
 * @param gsmNumber       Alt üye işyeri iletişim telefon numarası
 */
@ValidSubMerchantOnboarding
public record SubMerchantOnboardingRequestDto(
        @NotNull(message = "Sub-merchant type is required")
        SubMerchantType subMerchantType,

        @NotBlank(message = "IBAN is required")
        String iban,

        String tckn,

        String vkn,

        @NotBlank(message = "Contact name is required")
        String contactName,

        @NotBlank(message = "Address is required")
        String address,

        String companyName,

        @Email(message = "Invalid email format")
        String email,

        String gsmNumber
) {
}
