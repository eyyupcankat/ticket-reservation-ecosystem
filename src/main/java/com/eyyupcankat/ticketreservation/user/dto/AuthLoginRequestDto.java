package com.eyyupcankat.ticketreservation.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Kullanıcı giriş (Login / Authentication) istek gövdesi DTO sınıfı.
 *
 * <p><b>Mimarideki Amacı ve Önemi:</b>
 * <ul>
 *   <li>Kullanıcının sisteme kimliğini kanıtlamak için gönderdiği e-posta ve parola bilgilerini taşır.</li>
 *   <li><b>Fail-Fast Doğrulama:</b> Controller seviyesinde {@code @Valid} ile erken aşamada denetlenir;
 *       geçersiz veya boş istekler servis katmanına ve veritabanına ulaşmadan engellenir.</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Kullanıcı giriş isteği DTO")
public class AuthLoginRequestDto {

    @NotBlank(message = "Email cannot be blank")
    @Email(message = "Invalid email format")
    @Schema(description = "Kullanıcı e-posta adresi", example = "developer@example.com", requiredMode = Schema.RequiredMode.REQUIRED)
    private String email;

    @NotBlank(message = "Password cannot be blank")
    @Schema(description = "Kullanıcı parolası", example = "StrongPassword123!", requiredMode = Schema.RequiredMode.REQUIRED)
    private String password;
}

