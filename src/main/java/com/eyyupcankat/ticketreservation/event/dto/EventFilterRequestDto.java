package com.eyyupcankat.ticketreservation.event.dto;

import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Dinamik etkinlik filtreleme parametrelerini taşıyan DTO kriter nesnesi.
 *
 * <p>Spring MVC query parametrelerini bu nesneye otomatik olarak bağlar:
 * {@code GET /api/v1/events?name=Rock&venueName=KucukCiftlik&status=PUBLISHED&startDateFrom=2026-12-01T00:00:00}
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EventFilterRequestDto {

    /**
     * Etkinlik adı içinde büyük/küçük harf duyarsız arama (LIKE %name%).
     */
    private String name;

    /**
     * Mekan adı içinde büyük/küçük harf duyarsız arama (LIKE %venueName%).
     */
    private String venueName;

    /**
     * Etkinlik tarihi başlangıç filtresi (date >= startDateFrom).
     */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    private LocalDateTime startDateFrom;

    /**
     * Etkinlik tarihi bitiş filtresi (date <= startDateTo).
     */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
    private LocalDateTime startDateTo;

    /**
     * Etkinlik yayın durumu (DRAFT, PUBLISHED, CANCELLED, COMPLETED).
     */
    private EventStatus status;

    /**
     * Etkinliği oluşturan organizatör kullanıcı ID'si.
     */
    private UUID userId;

    /**
     * Onaylanmış etkinlik filtresi (true: sadece onaylılar, false: onaysızlar, null: hepsi).
     */
    private Boolean isVerified;

    /**
     * İptal edilmiş (CANCELLED) etkinlikleri aramaya dahil etme bayrağı (varsayılan: false).
     */
    @Builder.Default
    private Boolean includeCancelled = false;
}

