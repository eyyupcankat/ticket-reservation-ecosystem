package com.eyyupcankat.ticketreservation.event.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Etkinlik güncelleme (PUT /api/v1/events/{id}) istek gövdesi DTO sınıfı.
 *
 * <p><b>Domain & Bütünlük Kuralları:</b>
 * <ul>
 *   <li>Etkinlik adı boş bırakılamaz.</li>
 *   <li>Etkinlik tarihi zorunludur ve gelecekte bir zaman diliminde olmalıdır ({@link Future}).</li>
 *   <li>Mekan kimlik numarası ({@code venueId}) zorunludur; servis katmanı mekanı doğrulayarak
 *       isim ve adres bilgilerini etkinliğe bağlar.</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Etkinlik güncelleme istek DTO'su")
public class EventUpdateRequestDto {

    @NotBlank(message = "Event name cannot be blank")
    @Schema(description = "Etkinliğin yeni adı", example = "Rock Festival 2026", requiredMode = Schema.RequiredMode.REQUIRED)
    private String name;

    @NotNull(message = "Event date is required")
    @Future(message = "Event date must be in the future")
    @Schema(description = "Etkinlik tarihi (Gelecekte olmalıdır)", example = "2026-12-01T20:00:00", requiredMode = Schema.RequiredMode.REQUIRED)
    private LocalDateTime date;

    @NotNull(message = "Event end date is required")
    @Future(message = "Event end date must be in the future")
    @Schema(description = "Etkinlik bitiş tarihi (Gelecekte ve başlangıçtan sonra olmalıdır)", example = "2026-12-01T23:00:00", requiredMode = Schema.RequiredMode.REQUIRED)
    private LocalDateTime endDate;

    @Schema(description = "Dinamik etkinlik detayları (JSONB meta veri)", example = "{\"artists\": [\"Metallica\"], \"ageRestriction\": 18}")
    private EventMetadataDto eventDetails;

    @NotNull(message = "Venue ID is required")
    @Schema(description = "Etkinliğin düzenleneceği mekan kimlik numarası (UUID)", example = "123e4567-e89b-12d3-a456-426614174000", requiredMode = Schema.RequiredMode.REQUIRED)
    private UUID venueId;

    @AssertTrue(message = "Event end date must be after event start date")
    public boolean isEndDateAfterStartDate() {
        if (date == null || endDate == null) {
            return true;
        }
        return endDate.isAfter(date);
    }
}

