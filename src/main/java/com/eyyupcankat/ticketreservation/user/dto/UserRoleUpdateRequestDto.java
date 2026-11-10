package com.eyyupcankat.ticketreservation.user.dto;

import com.eyyupcankat.ticketreservation.user.enums.Role;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Admin kullanıcı rolü güncelleme (PATCH /api/v1/users/{id}/role) istek gövdesi DTO sınıfı.
 *
 * <p><b>Güvenlik & Rol Yönetimi:</b>
 * <ul>
 *   <li>Yalnızca sistem yöneticileri (ADMIN) tarafından çağrılabilir.</li>
 *   <li>Kullanıcının rolünü {@link Role#USER}, {@link Role#ORGANIZER} veya {@link Role#ADMIN}
 *       olarak değiştirmeyi sağlar.</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Kullanıcı rolü güncelleme istek DTO'su")
public class UserRoleUpdateRequestDto {

    @NotNull(message = "Role cannot be null")
    @Schema(description = "Yeni atanacak kullanıcı rolü", example = "ORGANIZER", requiredMode = Schema.RequiredMode.REQUIRED)
    private Role role;
}

