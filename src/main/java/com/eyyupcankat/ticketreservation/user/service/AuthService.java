package com.eyyupcankat.ticketreservation.user.service;

import com.eyyupcankat.ticketreservation.user.dto.AuthLoginRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.AuthRegisterRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.AuthResponseDto;
import com.eyyupcankat.ticketreservation.user.dto.LogoutRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.RefreshTokenRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserResponseDto;

/**
 * Kimlik doğrulama, kullanıcı kaydı ve token yaşam döngüsü operasyonları için servis sözleşmesi (Interface).
 *
 * <p><b>Mimari İlkeler:</b>
 * <ul>
 *   <li><b>DIP (Dependency Inversion Principle):</b> Controller ve diğer bileşenler concrete sınıfa
 *       değil, bu servis arayüzüne bağımlıdır.</li>
 *   <li><b>SRP (Single Responsibility Principle):</b> Sadece kimlik doğrulama, parola denetimi
 *       ve JWT token yönetiminden sorumludur.</li>
 * </ul>
 */
public interface AuthService {

    /**
     * Yeni bir kullanıcı veya organizatör hesabı açar, parolayı hash'ler ve JWT token paketi döner.
     *
     * <p><b>İş Kuralları:</b>
     * <ul>
     *   <li>E-posta mükerrerlik kontrolü yapılır. Sistemde kayıtlı ise {@code USER_ALREADY_EXISTS} fırlatılır.</li>
     *   <li>Parola BCrypt ile hash'lenir.</li>
     *   <li>{@code Role.ORGANIZER} seçilirse {@code isVerified = false} (Admin onayı bekler),
     *       {@code Role.USER} seçilirse {@code isVerified = true} olarak kaydedilir.</li>
     * </ul>
     *
     * @param request Kayıt bilgilerini içeren DTO
     * @return Access & Refresh Token ve kullanıcı bilgilerini içeren yanıt DTO'su
     */
    AuthResponseDto register(AuthRegisterRequestDto request);

    /**
     * Kullanıcı kimliğini (e-posta & parola) doğrular ve geçerli JWT token paketi döner.
     *
     * <p><b>İş Kuralları:</b>
     * <ul>
     *   <li>Hatalı e-posta veya parola girilirse {@code INVALID_CREDENTIALS} fırlatılır (Fail-Secure).</li>
     * </ul>
     *
     * @param request Giriş bilgilerini içeren DTO
     * @return Access & Refresh Token ve kullanıcı bilgilerini içeren yanıt DTO'su
     */
    AuthResponseDto login(AuthLoginRequestDto request);

    /**
     * Süresi dolan bir Access Token'ı geçerli bir Refresh Token ile yeniler.
     *
     * <p><b>İş Kuralları:</b>
     * <ul>
     *   <li>Refresh Token'ın imzası, süresi ve tipi ({@code type == "REFRESH"}) doğrulanır.</li>
     *   <li>Kullanıcının sistemdeki varlığı kontrol edilir ve yeni bir Access Token üretilir.</li>
     * </ul>
     *
     * @param request Refresh Token içeren DTO
     * @return Yeni Access Token içeren güncel yanıt DTO'su
     */
    AuthResponseDto refreshToken(RefreshTokenRequestDto request);

    /**
     * O anki oturum açmış (SecurityContextHolder içindeki) kullanıcının profil bilgilerini döner.
     *
     * <p><b>İş Kuralları:</b>
     * <ul>
     *   <li>Oturum açılmamışsa veya anonim kullanıcı ise {@code UNAUTHORIZED} fırlatılır.</li>
     *   <li>Kullanıcı veritabanında bulunamazsa {@code USER_NOT_FOUND} fırlatılır.</li>
     * </ul>
     *
     * @return Oturum açan kullanıcının temizlenmiş profil yanıtı
     */
    UserResponseDto getCurrentUser();

    /**
     * Kullanıcının yalnızca mevcut cihazdaki oturumunu kapatır (Tek Cihaz Çıkışı).
     *
     * <p><b>İş Kuralları:</b>
     * <ul>
     *   <li>Authorization başlığındaki Access Token ve gövdedeki Refresh Token doğrulanır.</li>
     *   <li>İki token'ın da aynı kimliğe ait olduğu (IDOR koruması) teyit edilir.</li>
     *   <li>Her iki token'ın {@code jti} kimliği kendi kalan ömürleri kadar Redis kara listesine alınır;
     *       diğer cihazlardaki oturumlar etkilenmez.</li>
     * </ul>
     *
     * @param authorizationHeader HTTP {@code Authorization: Bearer <token>} başlığı
     * @param request             Çıkış yapılacak cihazın Refresh Token bilgisini içeren DTO
     */
    void logout(String authorizationHeader, LogoutRequestDto request);

    /**
     * Kullanıcının tüm cihazlardaki aktif oturumlarını sonlandırır (Global Logout).
     *
     * <p><b>İş Kuralları:</b>
     * <ul>
     *   <li>Mevcut Access Token'ın {@code jti} kimliği kalan ömrü kadar kara listeye alınır.</li>
     *   <li>Kullanıcıya özel {@code blacklist:user:{email}:revoked_before} zaman damgası epoch saniye
     *       olarak Refresh Token ömrü kadar Redis'e yazılır; bu andan önce üretilmiş tüm Access ve
     *       Refresh token'lar geçersiz kılınır.</li>
     * </ul>
     *
     * @param authorizationHeader HTTP {@code Authorization: Bearer <token>} başlığı
     */
    void logoutAll(String authorizationHeader);
}

