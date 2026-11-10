package com.eyyupcankat.ticketreservation.venue.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Mekan güncelleme (PUT /api/v1/venues/{id}) istek gövdesi DTO sınıfı.
 *
 * <p><b>Domain & Bütünlük Kuralları:</b>
 * <ul>
 *   <li>Mekan adı, şehir ve açık adres boş bırakılamaz.</li>
 *   <li>Mekan kapasitesi belirtilmişse en az 1 olmalıdır.</li>
 *   <li>Şehir ve adres güncellenirken Aşama 3.3.1'deki çok katmanlı mükerrerlik kuralları
 *       (Global vs Organizatör tekilliği) işletilir.</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Mekan güncelleme istek DTO'su")
public class VenueUpdateRequestDto {

    @NotBlank(message = "Venue name cannot be blank")
    @Schema(description = "Mekanın yeni adı", example = "Harbiye Cemil Topuzlu Açıkhava Tiyatrosu", requiredMode = Schema.RequiredMode.REQUIRED)
    private String name;

    @NotBlank(message = "City cannot be blank")
    @Schema(description = "Mekanın bulunduğu şehir", example = "İstanbul", requiredMode = Schema.RequiredMode.REQUIRED)
    private String city;

    @NotBlank(message = "Address cannot be blank")
    @Schema(description = "Mekanın açık adresi", example = "Taşkışla Cad. Harbiye Mah. Şişli", requiredMode = Schema.RequiredMode.REQUIRED)
    private String address;

    @Min(value = 1, message = "Capacity must be at least 1")
    @Schema(description = "Mekan koltuk/izleyici kapasitesi", example = "5000")
    private Integer capacity;
}

