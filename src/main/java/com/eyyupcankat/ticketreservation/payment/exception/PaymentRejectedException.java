package com.eyyupcankat.ticketreservation.payment.exception;

/**
 * Ödeme geçidinin (örn. Iyzico) iş kuralları gereği işlemi kesin olarak reddettiği durumlarda
 * fırlatılan çalışma zamanı istisnasıdır.
 *
 * <p><b>Mimari Rolü:</b>
 * Yetersiz bakiye, süresi dolmuş/geçersiz kart, 3DS doğrulama başarısızlığı veya fraud reddi gibi
 * durumlar ödeme sağlayıcısının teknik olarak erişilemez olduğu anlamına gelmez. Bu nedenle:
 * <ul>
 *   <li>Resilience4j {@code Retry} politikası tarafından <b>yeniden denenmez</b> (ignore edilir),
 *       çünkü aynı isteği tekrar göndermek sonucu değiştirmez ve gecikmeyi artırır.</li>
 *   <li>Resilience4j {@code CircuitBreaker} hata istatistiğine <b>dahil edilmez</b> (ignore edilir),
 *       böylece kullanıcı kaynaklı kart redleri sağlıklı bir ödeme geçidinin devresini açmaz.</li>
 * </ul>
 *
 * <p><b>Hata Akışı:</b>
 * Üst katman servisler bu istisnayı yakalayarak {@link #getErrorCode()} ve {@link #getMessage()}
 * bilgileriyle birlikte {@code MessageType.PAYMENT_REJECTED} (HTTP 400 Bad Request) hatasına
 * dönüştürür.
 */
public class PaymentRejectedException extends RuntimeException {

    /**
     * Ödeme sağlayıcısının (Iyzico) döndürdüğü sağlayıcıya özgü hata kodu (örn. "10051").
     */
    private final String errorCode;

    /**
     * Sağlayıcı hata kodu ve red gerekçesi ile yeni bir {@code PaymentRejectedException} oluşturur.
     *
     * @param errorCode Ödeme geçidinin döndürdüğü hata kodu (loglama ve takip için kullanılır)
     * @param message   Ödemenin reddedilme gerekçesini açıklayan mesaj
     */
    public PaymentRejectedException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    /**
     * Ödeme geçidi tarafından iletilen hata kodunu döndürür.
     *
     * @return Sağlayıcı hata kodu (ör. Iyzico {@code errorCode} alanı); sağlanmadıysa {@code null} olabilir
     */
    public String getErrorCode() {
        return errorCode;
    }
}
