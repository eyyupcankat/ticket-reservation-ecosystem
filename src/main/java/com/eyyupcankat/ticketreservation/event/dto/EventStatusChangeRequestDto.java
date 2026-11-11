package com.eyyupcankat.ticketreservation.event.dto;

import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Etkinlik statü değişikliği talebi için veri transfer nesnesi (DTO).
 *
 * <p><b>Kullanım Senaryoları:</b>
 * <ul>
 *   <li>{@code PATCH /api/v1/events/{id}/status} uç noktasında kullanılır.</li>
 *   <li>Hedef durum (PUBLISHED, SUSPENDED, CANCELLED, COMPLETED) ve gerekirse açıklama/sebep içerir.</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EventStatusChangeRequestDto {

    @NotNull(message = "Target status is required")
    private EventStatus targetStatus;

    private String reason;
}

