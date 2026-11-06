package com.eyyupcankat.ticketreservation.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Süresi biten Access Token'ı yenilemek için Refresh Token taşıyan istek DTO sınıfı.
 *
 * <p><b>Mimarideki Amacı ve Önemi:</b>
 * <ul>
 *   <li>Kısa ömürlü (15 dk) Access Token'ın süresi bittiğinde, kullanıcının tekrar kullanıcı adı
 *       ve şifre girmesine gerek kalmadan güvenli biçimde yeni bir Access Token almasını sağlar.</li>
 *   <li>Refresh Token'ın boş olmaması {@code @NotBlank} ile garanti edilir.</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Refresh Token yenileme isteği DTO")
public class RefreshTokenRequestDto {

    @NotBlank(message = "Refresh token cannot be blank")
    @Schema(description = "Geçerli Refresh Token dizesi", example = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...", requiredMode = Schema.RequiredMode.REQUIRED)
    private String refreshToken;
}

