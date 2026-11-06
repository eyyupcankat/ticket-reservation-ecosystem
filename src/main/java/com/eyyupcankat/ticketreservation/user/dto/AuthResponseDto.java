package com.eyyupcankat.ticketreservation.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Başarılı kimlik doğrulama veya kayıt sonrasında istemciye dönülen JWT ve kullanıcı bilgi paketi.
 *
 * <p><b>Mimarideki Amacı ve Önemi:</b>
 * <ul>
 *   <li><b>Access Token:</b> İstemcinin korumalı API uçlarına erişirken HTTP {@code Authorization: Bearer <token>}
 *       başlığında ileteceği 15 dakikalık anahtar.</li>
 *   <li><b>Refresh Token:</b> Access token'ın ömrü bittiğinde yeni access token almak için kullanılacak 24 saatlik anahtar.</li>
 *   <li><b>Token Type:</b> Standart OAuth 2.0 / RFC 6750 uyumu adına varsayılan {@code "Bearer"}.</li>
 *   <li><b>Expires In:</b> Access token'ın milisaniye cinsinden geçerlilik süresi (İstemci tarafında cache ve timer kontrolü sağlar).</li>
 *   <li><b>User:</b> Parola hariç kullanıcı temel bilgileri (ID, email, rol, doğrulama durumu).</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Kimlik doğrulama yanıtı (Access Token & Refresh Token paketi)")
public class AuthResponseDto {

    @Schema(description = "15 dakika geçerli JWT Access Token", example = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...")
    private String accessToken;

    @Schema(description = "Uzun ömürlü JWT Refresh Token", example = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...")
    private String refreshToken;

    @Builder.Default
    @Schema(description = "Token yetkilendirme şeması tipi", example = "Bearer")
    private String tokenType = "Bearer";

    @Schema(description = "Access token geçerlilik süresi (milisaniye)", example = "900000")
    private Long expiresIn;

    @Schema(description = "Oturum açan kullanıcının temel profil bilgileri")
    private UserResponseDto user;
}

