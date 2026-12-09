package com.eyyupcankat.ticketreservation.user.controller;

import com.eyyupcankat.ticketreservation.user.dto.AuthLoginRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.AuthRegisterRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.AuthResponseDto;
import com.eyyupcankat.ticketreservation.user.dto.LogoutRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.RefreshTokenRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserResponseDto;
import com.eyyupcankat.ticketreservation.user.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Kimlik doğrulama, kullanıcı kaydı ve token yenileme REST API uç noktaları.
 *
 * <p><b>Mimari Prensipler:</b>
 * <ul>
 *   <li><b>DIP (Dependency Inversion):</b> Controller, concrete sınıf yerine {@link AuthService} interface'ine enjekte olur.</li>
 *   <li><b>DTO İzolasyonu:</b> Entity katmanı asla dış dünyaya sızdırılmaz; tüm giriş/çıkış DTO'lar üzerinden yürütülür.</li>
 *   <li><b>GlobalResponseHandler Entegrasyonu:</b> Dönen DTO'lar sistem genelindeki
 *       {@code ControllerResponse<T>} zarfına otomatik olarak sarılır.</li>
 *   <li><b>Fail-Fast Validation:</b> {@code @Valid} anotasyonu ile istek payload'ı erken aşamada denetlenir.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication Management", description = "Kullanıcı kayıt, giriş, token yenileme ve profil uç noktaları")
public class AuthController {

    private final AuthService authService;

    /**
     * POST /api/v1/auth/register → Yeni kullanıcı veya organizatör kaydı.
     *
     * @param request Kayıt bilgilerini içeren DTO
     * @return 201 Created durum kodu ve üretilen JWT token paketi
     */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Yeni kullanıcı kaydı", description = "Sisteme yeni bir kullanıcı veya organizatör kaydeder ve JWT token paketi döner.")
    @ApiResponse(responseCode = "201", description = "Kullanıcı başarıyla kaydedildi")
    @ApiResponse(responseCode = "400", description = "Geçersiz istek parametreleri")
    @ApiResponse(responseCode = "409", description = "E-posta adresi zaten kullanımda")
    public AuthResponseDto register(@Valid @RequestBody AuthRegisterRequestDto request) {
        return authService.register(request);
    }

    /**
     * POST /api/v1/auth/login → Kullanıcı kimlik doğrulama ve giriş.
     *
     * @param request E-posta ve parola bilgilerini içeren DTO
     * @return 200 OK durum kodu ve üretilen JWT token paketi
     */
    @PostMapping("/login")
    @ResponseStatus(HttpStatus.OK)
    @Operation(summary = "Kullanıcı girişi", description = "Kullanıcı kimliğini doğrular ve Access & Refresh token üretir.")
    @ApiResponse(responseCode = "200", description = "Giriş başarılı")
    @ApiResponse(responseCode = "401", description = "Hatalı e-posta veya parola")
    public AuthResponseDto login(@Valid @RequestBody AuthLoginRequestDto request) {
        return authService.login(request);
    }

    /**
     * POST /api/v1/auth/refresh → Refresh Token ile yeni Access Token alma.
     *
     * @param request Refresh Token içeren DTO
     * @return 200 OK durum kodu ve yenilenmiş Access Token
     */
    @PostMapping("/refresh")
    @ResponseStatus(HttpStatus.OK)
    @Operation(summary = "Access Token yenileme", description = "Geçerli bir Refresh Token kullanarak yeni bir 15 dakikalık Access Token üretir.")
    @ApiResponse(responseCode = "200", description = "Token başarıyla yenilendi")
    @ApiResponse(responseCode = "401", description = "Geçersiz, süresi dolmuş veya hatalı tipte Refresh Token")
    public AuthResponseDto refreshToken(@Valid @RequestBody RefreshTokenRequestDto request) {
        return authService.refreshToken(request);
    }

    /**
     * GET /api/v1/auth/me → Oturum açmış aktif kullanıcının kendi profilini getirmesi.
     *
     * @return 200 OK durum kodu ve kullanıcının profil bilgileri
     */
    @GetMapping("/me")
    @ResponseStatus(HttpStatus.OK)
    @Operation(summary = "Mevcut kullanıcı profili", description = "Oturum açan aktif kullanıcının kimlik ve profil bilgilerini döner.")
    @ApiResponse(responseCode = "200", description = "Profil bilgileri getirildi")
    @ApiResponse(responseCode = "401", description = "Oturum açılmamış veya geçersiz token")
    public UserResponseDto getCurrentUser() {
        return authService.getCurrentUser();
    }

    /**
     * POST /api/v1/auth/logout → Mevcut cihazdaki oturumu güvenli biçimde kapatır (Tek Cihaz Çıkışı).
     *
     * @param authorizationHeader Bearer Access Token içeren Authorization başlığı
     * @param request             Cihaza ait Refresh Token bilgisini içeren DTO
     * @return Çıkış onay mesajı
     */
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.OK)
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Tek cihazdan çıkış", description = "Mevcut cihazın Access ve Refresh token'larını Redis kara listesine alarak oturumu sonlandırır.")
    @ApiResponse(responseCode = "200", description = "Mevcut cihazdan çıkış başarılı")
    @ApiResponse(responseCode = "400", description = "Geçersiz veya eksik refreshToken gövdesi")
    @ApiResponse(responseCode = "401", description = "Oturum açılmamış veya geçersiz token")
    @ApiResponse(responseCode = "403", description = "Başka kullanıcıya ait refresh token ile çıkış denemesi (IDOR)")
    public Map<String, String> logout(
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorizationHeader,
            @Valid @RequestBody LogoutRequestDto request) {
        authService.logout(authorizationHeader, request);
        return Map.of("message", "Logged out successfully from current device.");
    }

    /**
     * POST /api/v1/auth/logout-all → Kullanıcının tüm cihazlardaki oturumlarını sonlandırır (Global Logout).
     *
     * @param authorizationHeader Bearer Access Token içeren Authorization başlığı
     * @return Global çıkış onay mesajı
     */
    @PostMapping("/logout-all")
    @ResponseStatus(HttpStatus.OK)
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Tüm cihazlardan çıkış", description = "Kullanıcının tüm cihazlardaki eski Access ve Refresh token'larını revoked_before zaman damgası ile geçersiz kılar.")
    @ApiResponse(responseCode = "200", description = "Tüm cihazlardan çıkış başarılı")
    @ApiResponse(responseCode = "401", description = "Oturum açılmamış veya geçersiz token")
    public Map<String, String> logoutAll(
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorizationHeader) {
        authService.logoutAll(authorizationHeader);
        return Map.of("message", "Logged out successfully from all devices.");
    }
}

