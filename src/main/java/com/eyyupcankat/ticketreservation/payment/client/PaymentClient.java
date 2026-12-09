package com.eyyupcankat.ticketreservation.payment.client;

import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeResult;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundResult;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentGatewayException;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentRejectedException;

/**
 * Harici ödeme geçidi (Payment Gateway - örn. Iyzico) işlemlerini soyutlayan Dependency Inversion
 * Principle (DIP) istemci arayüzüdür.
 *
 * <p><b>Mimari Rolü (SOLID - OCP & DIP):</b>
 * Üst katman servisler (örn. {@code PaymentService}, {@code TicketPurchaseService}) hiçbir zaman
 * somut bir Iyzico veya Mock istemci sınıfına doğrudan bağımlı olmaz; yalnızca bu arayüze bağımlıdır.
 * Bu sayede:
 * <ul>
 *   <li>{@code iyzico.mode=mock} ile yerel geliştirme ve testlerde harici ağ çağrısı olmadan
 *       çalışılabilir.</li>
 *   <li>{@code iyzico.mode=live} ile gerçek Iyzico REST API istemcisi devreye alınabilir.</li>
 *   <li>Gelecekte farklı bir ödeme sağlayıcısı (Stripe, Adyen vb.) eklendiğinde iş mantığı
 *       değiştirilmeden yeni bir implementasyon entegre edilebilir (Open/Closed Principle).</li>
 * </ul>
 *
 * <p><b>Hata Sözleşmesi:</b>
 * Tüm implementasyonlar, ağ/zaman aşımı/5xx gibi geçici altyapı sorunlarında
 * {@link PaymentGatewayException}, kart reddi/yetersiz bakiye gibi kesin iş redlerinde ise
 * {@link PaymentRejectedException} fırlatmalıdır.
 */
public interface PaymentClient {

    /**
     * Verilen ödeme isteği için harici ödeme geçidi üzerinden tahsilat (charge) işlemini gerçekleştirir.
     *
     * <p><b>Akış & Kenar Durumlar:</b>
     * İstek sağlayıcıya iletilir; onaylandığında işlem kimliklerini içeren {@link PaymentChargeResult}
     * döndürülür. Geçici ağ/sunucu hatalarında {@link PaymentGatewayException}, kart veya bakiye
     * kaynaklı kesin redlerde {@link PaymentRejectedException} fırlatılır.
     *
     * @param request Tahsilat tutarı, kart token'ı, alıcı ve alt üye işyeri bilgilerini içeren istek
     * @return Ödeme sağlayıcısının döndürdüğü onaylanmış tahsilat sonucu
     * @throws PaymentGatewayException  Ödeme geçidine erişilemediğinde veya geçici sunucu hatası oluştuğunda
     * @throws PaymentRejectedException Ödeme geçidi işlemi iş kuralları gereği reddettiğinde
     */
    PaymentChargeResult charge(PaymentChargeRequest request);

    /**
     * Daha önce tahsil edilmiş bir ödeme için harici ödeme geçidi üzerinden iade (refund) işlemini
     * gerçekleştirir.
     *
     * <p><b>Akış & Kenar Durumlar:</b>
     * Orijinal ödeme ve kalem işlem kimlikleri kullanılarak iade talebi iletilir. Sağlayıcı erişilemezse
     * {@link PaymentGatewayException}, iade iş kurallarınca reddedilirse (örn. geçersiz tutar veya
     * zaten iade edilmiş işlem) {@link PaymentRejectedException} fırlatılır.
     *
     * @param request İade edilecek işlem kimlikleri, tutar ve gerekçe bilgilerini içeren istek
     * @return Ödeme sağlayıcısının döndürdüğü onaylanmış iade sonucu
     * @throws PaymentGatewayException  İade servisine erişilemediğinde veya geçici sunucu hatası oluştuğunda
     * @throws PaymentRejectedException İade talebi sağlayıcı tarafından iş kuralları gereği reddedildiğinde
     */
    PaymentRefundResult refund(PaymentRefundRequest request);

    /**
     * Pazaryeri (Marketplace) emanet (escrow) modelinde, etkinlik tamamlandıktan sonra ilgili
     * ödeme kaleminin organizatöre (alt üye işyerine) aktarılmasını onaylar.
     *
     * <p><b>Akış & Kenar Durumlar:</b>
     * Iyzico Marketplace akışında tahsil edilen tutar etkinlik gerçekleşene kadar emanette bekletilir.
     * Bu metot, ilgili {@code paymentItemTransId} için onay (approval) çağrısını gerçekleştirir.
     * Geçici altyapı hatalarında {@link PaymentGatewayException}, geçersiz/onaylanamaz kalem
     * durumlarında {@link PaymentRejectedException} fırlatılır.
     *
     * @param paymentItemTransId Onaylanacak ödeme kaleminin sağlayıcı işlem kimliği
     *                           (Iyzico {@code paymentTransactionId})
     * @throws PaymentGatewayException  Ödeme geçidine erişilemediğinde veya geçici sunucu hatası oluştuğunda
     * @throws PaymentRejectedException Emanet onayı sağlayıcı tarafından reddedildiğinde
     */
    void approveEscrow(String paymentItemTransId);
}
