package com.eyyupcankat.ticketreservation.payment.dto;

import com.eyyupcankat.ticketreservation.payment.enums.SubMerchantType;

/**
 * Alan katmanı ({@code SubMerchantService}) ile harici alt üye işyeri istemcisi
 * ({@code SubMerchantClient}) arasındaki sözleşmeyi tanımlayan değişmez (immutable) komut DTO'sudur.
 *
 * @param conversationId        İstek-yanıt eşleştirmesi ve izlenebilirlik için benzersiz kimlik
 * @param subMerchantExternalId Platformdaki organizatör kullanıcının benzersiz dış kimliği (UUID metni)
 * @param subMerchantType       Alt üye işyeri tüzel kişilik tipi
 * @param iban                  Boşlukları temizlenmiş ve büyük harfe normalize edilmiş TR IBAN
 * @param tckn                  Bireysel / şahıs şirketi için TCKN (diğer tiplerde {@code null})
 * @param vkn                   Limited / anonim şirket için VKN (diğer tiplerde {@code null})
 * @param contactName           Yetkili kişi adı
 * @param address               Yasal adres bilgisi
 * @param companyName           Ticari unvan (opsiyonel)
 * @param email                 İletişim e-posta adresi
 * @param gsmNumber             İletişim telefon numarası
 */
public record SubMerchantCreateCommand(
        String conversationId,
        String subMerchantExternalId,
        SubMerchantType subMerchantType,
        String iban,
        String tckn,
        String vkn,
        String contactName,
        String address,
        String companyName,
        String email,
        String gsmNumber
) {
}
