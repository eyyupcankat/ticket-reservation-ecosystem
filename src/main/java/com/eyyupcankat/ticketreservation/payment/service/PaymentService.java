package com.eyyupcankat.ticketreservation.payment.service;

import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeResult;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundResult;

/**
 * Ödeme tahsilatı, iade ve pazaryeri emanet (escrow) onayı işlemlerini yöneten servis arayüzü.
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * <ul>
 *   <li><b>Dependency Inversion Principle (DIP):</b> Bilet satın alma (Stage 6.2) ve etkinlik iptal/iade
 *       servisleri somut ödeme istemcisine veya Resilience4j detaylarına değil, yalnızca bu arayüze
 *       bağımlı olur.</li>
 *   <li><b>Hata Dayanıklılığı Soyutlaması:</b> Uygulayan sınıf ({@link PaymentServiceImpl}), ağ geçidi
 *       çağrılarını devre kesici (Circuit Breaker) ve tekrar deneme (Retry) koruma katmanları altında
 *       çalıştırır ve tüm dış hataları alan (domain) seviyesindeki {@code BaseException} sözleşmesine çevirir.</li>
 * </ul>
 */
public interface PaymentService {

    /**
     * Verilen tahsilat isteği için harici ödeme ağ geçidi üzerinden ödeme alır.
     *
     * @param request Tutar, para birimi, kart token'ı ve pazaryeri bilgilerini içeren tahsilat isteği
     * @return Başarılı tahsilat sonucunda üretilen işlem kimliklerini içeren {@link PaymentChargeResult}
     */
    PaymentChargeResult charge(PaymentChargeRequest request);

    /**
     * Daha önce tahsil edilmiş bir ödeme için iade (refund) işlemini gerçekleştirir.
     *
     * @param request İade edilecek ödeme kimliği, tutar ve gerekçesini içeren istek
     * @return Başarılı iade işleminin sonuç bilgilerini içeren {@link PaymentRefundResult}
     */
    PaymentRefundResult refund(PaymentRefundRequest request);

    /**
     * Pazaryeri emanet (escrow) havuzunda tutulan bir ödeme kalemini onaylayarak
     * hakedişin alt üye iş yerine (organizatöre) aktarılmasını tetikler.
     *
     * @param paymentItemTransId Onaylanacak ödeme kalemi işlem kimliği
     */
    void approveEscrow(String paymentItemTransId);
}
