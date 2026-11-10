package com.eyyupcankat.ticketreservation.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Kullanıcı profil güncelleme istek (PUT /api/v1/users/{id}) gövdesi DTO sınıfı.
 *
 * <p><b>Güvenlik & Mass Assignment Koruması:</b>
 * <ul>
 *   <li>Kullanıcılar profil güncellerken kendi ad/soyad ve telefon numaralarını değiştirebilirler.</li>
 *   <li><b>Kritik Güvenlik Kuralı:</b> {@code role}, {@code isVerified} veya {@code isSuspended} gibi
 *       yetki ve güvenlik alanları bu DTO içerisinde kesinlikle yer almaz. Böylece yetki yükseltme
 *       (Privilege Escalation / Mass Assignment) zafiyetleri önlenir.</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Kullanıcı profil bilgileri güncelleme istek DTO'su")
public class UserUpdateRequestDto {

    @NotBlank(message = "Name cannot be blank")
    @Schema(description = "Kullanıcının tam adı ve soyadı", example = "Ahmet Yılmaz", requiredMode = Schema.RequiredMode.REQUIRED)
    private String name;

    @Schema(description = "Kullanıcının telefon numarası", example = "+905551234567")
    private String phoneNumber;
}

