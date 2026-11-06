package com.eyyupcankat.ticketreservation.common.security.jwt;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/**
 * Enterprise JWT yapılandırma özelliklerini tutan konfigürasyon sınıfı.
 *
 * <p><b>Açık ve Belirgin Ortam Değişkeni Bağlama (Explicit Binding):</b>
 * <ul>
 *   <li>Her alanın üzerinde {@code @Value} anotasyonu ile hangi ortam değişkenine ({@code .env})
 *       ve hangi YAML anahtarına karşılık geldiği açıkça (açık kaynak standardında) belirtilmiştir.</li>
 *   <li><b>secretKey:</b> Doğrudan {@code JWT_SECRET_KEY} ortam değişkenine veya YAML'daki {@code jwt.secret-key}'e bağlanır.</li>
 *   <li><b>expirationMs:</b> Doğrudan {@code JWT_EXPIRATION_MS} ortam değişkenine bağlanır (Varsayılan: 15 dk).</li>
 *   <li><b>refreshExpirationMs:</b> Doğrudan {@code JWT_REFRESH_EXPIRATION_MS} ortam değişkenine bağlanır (Varsayılan: 24 saat).</li>
 *   <li><b>Fail-Fast Doğrulama:</b> {@code @Validated} ve {@code @NotBlank} sayesinde secret key eksikse
 *       uygulama başlamaz ve güvensiz çalışma engellenir.</li>
 * </ul>
 */
@Getter
@Setter
@Component
@Validated
@ConfigurationProperties(prefix = "jwt")
public class JwtProperties {

    /**
     * HMAC-SHA256 imzası için kriptografik gizli anahtar (En az 256-bit Base64 dizesi).
     * <p>Doğrudan '.env' dosyasındaki {@code JWT_SECRET_KEY} üzerinden enjekte edilir.
     */
    @NotBlank(message = "JWT secret key must not be blank. Please configure JWT_SECRET_KEY in your .env file.")
    @Value("${JWT_SECRET_KEY:${jwt.secret-key}}")
    private String secretKey;

    /**
     * Access Token geçerlilik süresi (milisaniye cinsinden).
     * <p>Varsayılan: 900.000 ms (15 dakika). Doğrudan {@code JWT_EXPIRATION_MS} ile kontrol edilir.
     */
    @Positive(message = "JWT access token expiration time must be a positive duration.")
    @Value("${JWT_EXPIRATION_MS:${jwt.expiration-ms:900000}}")
    private long expirationMs = 900_000L;

    /**
     * Refresh Token geçerlilik süresi (milisaniye cinsinden).
     * <p>Varsayılan: 86.400.000 ms (24 saat). Doğrudan {@code JWT_REFRESH_EXPIRATION_MS} ile kontrol edilir.
     */
    @Positive(message = "JWT refresh token expiration time must be a positive duration.")
    @Value("${JWT_REFRESH_EXPIRATION_MS:${jwt.refresh-expiration-ms:86400000}}")
    private long refreshExpirationMs = 86_400_000L;
}
