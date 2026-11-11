package com.eyyupcankat.ticketreservation.report.dto;

import com.eyyupcankat.ticketreservation.report.enums.ReportReason;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Etkinlik şikayet oluşturma istek DTO'su.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EventReportCreateRequestDto {

    @NotNull(message = "Report reason is required")
    private ReportReason reason;

    @Size(max = 1000, message = "Description cannot exceed 1000 characters")
    private String description;
}

