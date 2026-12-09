package com.eyyupcankat.ticketreservation.common.security.blacklist;

/**
 * JWT Token iptali (Blacklist) ve oturum geçersizleştirme sözleşmesi (DIP).
 *
 * <p><b>Mimari Amaç:</b>
 * <ul>
 *   <li>Stateless JWT mimarisinde kullanıcı çıkış yaptığında ({@code /logout} veya {@code /logout-all})
 *       henüz süresi dolmamış token'ların ("Zombie Token") API'ye erişimini engellemek için
 *       Redis tabanlı kara liste yönetimini soyutlar.</li>
 *   <li><b>DIP (Dependency Inversion Principle):</b> Güvenlik filtresi ({@code JwtAuthenticationFilter})
 *       ve servis katmanı ({@code AuthServiceImpl}) doğrudan Redis istemcisine değil, bu arayüze bağımlıdır.
 *       Böylece {@code @WebMvcTest} ve birim testlerinde kolayca izole edilebilir.</li>
 * </ul>
 */
public interface TokenBlacklistService {

    /**
     * Belirtilen JWT kimliğini ({@code jti}) kalan ömrü kadar Redis kara listesine ekler.
     * Tek cihazdan çıkış ({@code /logout}) akışında Access ve Refresh token'ları iptal etmek için kullanılır.
     *
     * @param jti   Token'ın benzersiz kimliği (JWT ID)
     * @param ttlMs Token'ın kalan geçerlilik süresi (milisaniye)
     */
    void blacklistToken(String jti, long ttlMs);

    /**
     * Belirtilen kullanıcının verilen epoch saniye zaman damgasından önce üretilmiş tüm token'larını
     * geçersiz kılar. Tüm cihazlardan çıkış ({@code /logout-all}) ve şifre değişikliği akışlarında kullanılır.
     *
     * @param email                    Kullanıcı e-posta adresi
     * @param revokedBeforeEpochSecond İptal sınır zamanı (epoch saniye)
     * @param ttlMs                    Kaydın Redis'te tutulacağı süre (genellikle Refresh Token ömrü, ms)
     */
    void revokeAllUserTokensBefore(String email, long revokedBeforeEpochSecond, long ttlMs);

    /**
     * Verilen {@code jti} kimliğinin doğrudan kara listede olup olmadığını kontrol eder.
     *
     * @param jti Token'ın benzersiz kimliği
     * @return Kara listede ise {@code true}, değilse {@code false}
     */
    boolean isTokenBlacklisted(String jti);

    /**
     * Kullanıcının {@code revoked_before} kaydına göre verilen {@code iat} (Issued-At) zamanına sahip
     * token'ın geçersiz kılınıp kılınmadığını kontrol eder.
     *
     * @param email               Kullanıcı e-posta adresi
     * @param issuedAtEpochSecond Token'ın üretim zamanı (epoch saniye)
     * @return Token kullanıcı bazlı toplu iptal kapsamında ise {@code true}
     */
    boolean isTokenRevokedForUser(String email, long issuedAtEpochSecond);

    /**
     * Bir token'ın hem tekil {@code jti} kara listesi hem de kullanıcı bazlı {@code revoked_before}
     * zaman damgası açısından iptal edilip edilmediğini tek adımda doğrular.
     *
     * @param jti                 Token'ın benzersiz kimliği
     * @param email               Kullanıcı e-posta adresi
     * @param issuedAtEpochSecond Token'ın üretim zamanı (epoch saniye)
     * @return Token iptal edilmişse {@code true}, geçerliyse {@code false}
     */
    boolean isTokenRevoked(String jti, String email, long issuedAtEpochSecond);
}
