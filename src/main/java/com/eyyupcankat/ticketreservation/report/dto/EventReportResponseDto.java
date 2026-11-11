package com.eyyupcankat.ticketreservation.report.dto;

import com.eyyupcankat.ticketreservation.report.enums.ReportReason;
import com.eyyupcankat.ticketreservation.report.enums.ReportStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Etkinlik şikayet yanıt DTO'su.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EventReportResponseDto {

    private UUID id;
    private UUID eventId;
    private UUID reporterId;
    private ReportReason reason;
    private String description;
    private ReportStatus status;
    private boolean isVerifiedBuyer;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}

