package com.eyyupcankat.ticketreservation.report.entity;

import com.eyyupcankat.ticketreservation.common.entity.BaseEntity;
import com.eyyupcankat.ticketreservation.report.enums.ReportReason;
import com.eyyupcankat.ticketreservation.report.enums.ReportStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.util.UUID;

/**
 * Topluluk tabanlı güvenlik ve fraud bildirimlerini saklayan entity sınıfı.
 *
 * <p><b>Mimarideki Rolü:</b>
 * Kullanıcıların şüpheli, sahte veya kurallara aykırı etkinlikleri platform yönetimine bildirmesini sağlar.
 * 5 ve üzeri bekleyen (PENDING) şikayete ulaşan etkinlikler otomatik olarak SUSPENDED statüsüne alınır.
 * Mükerrer şikayetleri engellemek adına (event_id, reporter_id) tekildir.
 */
@Entity
@Table(name = "event_reports", uniqueConstraints = {
        @UniqueConstraint(name = "uk_event_reporter", columnNames = {"event_id", "reporter_id"})
})
@SQLDelete(sql = "UPDATE event_reports SET is_deleted = true WHERE id = ?")
@SQLRestriction("is_deleted = false")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EventReport extends BaseEntity {

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "reporter_id", nullable = false)
    private UUID reporterId;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false, length = 50)
    private ReportReason reason;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private ReportStatus status = ReportStatus.PENDING;

    @Builder.Default
    @Column(name = "is_verified_buyer", nullable = false)
    private boolean isVerifiedBuyer = false;
}
