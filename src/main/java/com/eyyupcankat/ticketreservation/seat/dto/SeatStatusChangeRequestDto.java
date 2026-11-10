package com.eyyupcankat.ticketreservation.seat.dto;

import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Koltuk statü değişikliği talebi için veri transfer nesnesi (DTO).
 *
 * <p><b>Kullanım Senaryoları:</b>
 * <ul>
 *   <li>{@code PATCH /api/v1/seats/{id}/status} uç noktasında kullanılır.</li>
 *   <li>Organizatör veya Admin tarafından koltuğun bloke edilmesi (BLOCKED) veya
 *       blokesinin kaldırılması (AVAILABLE) işlemlerinde hedef statüyü taşır.</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SeatStatusChangeRequestDto {

    @NotNull(message = "Target status is required")
    private SeatStatus targetStatus;
}

