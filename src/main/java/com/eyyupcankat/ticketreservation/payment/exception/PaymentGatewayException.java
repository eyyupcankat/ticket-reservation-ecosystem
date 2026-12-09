package com.eyyupcankat.ticketreservation.payment.exception;

/**
 * Ödeme geçidi (Payment Gateway - örn. Iyzico) ile kurulan ağ veya altyapı iletişiminde
 * geçici/teknik bir hata oluştuğunda fırlatılan çalışma zamanı istisnasıdır.
 *
 * <p><b>Mimari Rolü:</b>
 * Sistemde ödeme hatalarını iki temel kategoriye ayırırız:
 * <ol>
 *   <li><b>Altyapı / Geçici Hatalar ({@code PaymentGatewayException}):</b> Bağlantı zaman aşımı
 *       (timeout), HTTP 5xx sunucu hatası, ağ kesintisi gibi dış sağlayıcı kaynaklı geçici
 *       aksaklıklardır. Resilience4j {@code Retry} mekanizması tarafından yeniden denenir ve
 *       {@code CircuitBreaker} hata oranına (failure rate) dahil edilir.</li>
 *   <li><b>İş Kuralı Redleri ({@link PaymentRejectedException}):</b> Yetersiz bakiye, geçersiz kart
 *       gibi kesin red durumlarıdır; yeniden denenmez ve devre kesiciyi tetiklemez.</li>
 * </ol>
 *
 * <p><b>Hata Akışı:</b>
 * Bu istisna yakalandığında veya devre kesici açıkken (OPEN) üst katmanda
 * {@code MessageType.PAYMENT_GATEWAY_UNAVAILABLE} / {@code REFUND_GATEWAY_UNAVAILABLE}
 * (HTTP 503 Service Unavailable) şeklinde istemciye dönülmesi beklenir.
 */
public class PaymentGatewayException extends RuntimeException {

    /**
     * Yalnızca açıklayıcı hata mesajı ile yeni bir {@code PaymentGatewayException} oluşturur.
     *
     * @param message Altyapı hatasının teknik açıklamasını içeren mesaj
     */
    public PaymentGatewayException(String message) {
        super(message);
    }

    /**
     * Açıklayıcı hata mesajı ve kök neden (cause) istisnası ile yeni bir
     * {@code PaymentGatewayException} oluşturur.
     *
     * @param message Altyapı hatasının teknik açıklamasını içeren mesaj
     * @param cause   Ağ zaman aşımı, I/O hatası veya HTTP istemci istisnası gibi kök neden
     */
    public PaymentGatewayException(String message, Throwable cause) {
        super(message, cause);
    }
}
