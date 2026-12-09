package com.eyyupcankat.ticketreservation.payment.client;

import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantCreateCommand;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantCreateResult;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentGatewayException;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentRejectedException;

/**
 * Harici ödeme sağlayıcısı üzerinde Pazaryeri alt üye işyeri (Sub-Merchant KYC) kaydı
 * oluşturmak için kullanılan Bağımlılık Tersine Çevirme (DIP) arayüzüdür.
 *
 * <p><b>Mimari Rolü:</b>
 * İş mantığı katmanı ({@code SubMerchantServiceImpl}) doğrudan Iyzico HTTP istemcisine değil,
 * bu soyutlamaya bağımlıdır. Böylece {@code iyzico.mode} ayarına göre {@code mock} veya
 * {@code live} implementasyonları çalışma zamanında şeffaf biçimde değiştirilebilir.
 */
public interface SubMerchantClient {

    /**
     * Sağlayıcı tarafında yeni bir alt üye işyeri kaydı oluşturur ve üretilen
     * {@code subMerchantKey} değerini döndürür.
     *
     * @param command Alt üye işyeri kimlik, IBAN ve iletişim bilgilerini içeren komut nesnesi
     * @return Sağlayıcının ürettiği {@code subMerchantKey} ve işlem zamanını içeren sonuç
     * @throws PaymentRejectedException Sağlayıcı iş kuralları / KYC doğrulaması nedeniyle
     *                                  başvuruyu reddederse (4xx / failure)
     * @throws PaymentGatewayException  Sağlayıcıya ulaşılamadığında, zaman aşımı veya 5xx
     *                                  sunucu hatası oluştuğunda
     */
    SubMerchantCreateResult createSubMerchant(SubMerchantCreateCommand command);
}
