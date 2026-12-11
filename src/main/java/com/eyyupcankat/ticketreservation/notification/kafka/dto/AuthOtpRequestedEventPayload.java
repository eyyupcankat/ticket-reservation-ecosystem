package com.eyyupcankat.ticketreservation.notification.kafka.dto;

/**
 * Kullanıcı kimlik doğrulama veya işlem onayı için tek kullanımlık şifre (OTP) talep edildiğinde
 * {@code auth-otp-requested} Kafka topic'ine yayınlanan olay yükünü temsil eden DTO kaydı.
 *
 * <p><b>Güvenlik Notu:</b> {@code otpCode} alanı hassas kimlik doğrulama verisi içerdiğinden
 * tüketici katmanında ve e-posta göndericisinde asla düz metin olarak loglanmamalıdır.
 *
 * @param email   OTP kodunun gönderileceği kullanıcı e-posta adresi
 * @param otpCode üretilen tek kullanımlık doğrulama kodu
 * @param purpose OTP talebinin amacı (örn. {@code "LOGIN"}, {@code "PASSWORD_RESET"})
 */
public record AuthOtpRequestedEventPayload(
        String email,
        String otpCode,
        String purpose
) {
}
