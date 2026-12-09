package com.eyyupcankat.ticketreservation.user.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Tek cihazdan güvenli çıkış ({@code POST /api/v1/auth/logout}) isteği için DTO.
 *
 * <p>Kullanıcının yalnızca çıkış yaptığı cihazdaki oturumunu sonlandırmak amacıyla,
 * HTTP {@code Authorization} başlığındaki Access Token'a ek olarak bu cihazın
 * {@code refreshToken} değerini taşır.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LogoutRequestDto {

    @NotBlank(message = "Refresh token must not be blank.")
    private String refreshToken;
}
