package com.eyyupcankat.ticketreservation.user.dto;

import com.eyyupcankat.ticketreservation.user.enums.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Kullanıcı ve Organizatör kayıt (Registration) istek gövdesi DTO sınıfı.
 *
 * <p><b>Mimarideki Amacı ve Önemi:</b>
 * <ul>
 *   <li>Yeni bir kullanıcı ya da organizatör hesabı oluştururken istemciden gelen verileri karşılar.</li>
 *   <li><b>Güvenlik Kuralı:</b> İstemci rol belirtmezse varsayılan olarak {@link Role#USER} atanır.
 *       Eğer {@link Role#ORGANIZER} rolü talep edilirse, sistem organizatör hesabını
 *       doğrudan aktif etmez; {@code isVerified = false} olarak işaretler ve Admin onayına sunar.</li>
 *   <li><b>Parola Güvenliği:</b> En az 6 karakter sınırı getirilerek zayıf parola kullanımı engellenir.</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Kullanıcı kayıt isteği DTO")
public class AuthRegisterRequestDto {

    @NotBlank(message = "Email cannot be blank")
    @Email(message = "Invalid email format")
    @Schema(description = "Kayıt olunacak e-posta adresi", example = "newuser@example.com", requiredMode = Schema.RequiredMode.REQUIRED)
    private String email;

    @NotBlank(message = "Password cannot be blank")
    @Size(min = 6, message = "Password must be at least 6 characters")
    @Schema(description = "Kullanıcı parolası (en az 6 karakter)", example = "SecretPassword123!", requiredMode = Schema.RequiredMode.REQUIRED)
    private String password;

    @Builder.Default
    @Schema(description = "Talep edilen rol (USER veya ORGANIZER). Boş bırakılırsa varsayılan USER atanır.", example = "USER")
    private Role role = Role.USER;
}

