package com.eyyupcankat.ticketreservation.event.entity;

import com.eyyupcankat.ticketreservation.common.entity.BaseEntity;
import com.eyyupcankat.ticketreservation.event.dto.EventMetadataDto;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.state.EventState;
import com.eyyupcankat.ticketreservation.event.state.EventStateFactory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.PostLoad;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Organizatör tarafından oluşturulan bir etkinliği temsil eden varlık sınıfı.
 *
 * <p><b>Mimari Prensipler:</b>
 * <ul>
 *   <li><b>State Pattern:</b> Etkinlik yaşam döngüsü (DRAFT, PUBLISHED, SUSPENDED, CANCELLED, COMPLETED)
 *       durum makinesi prensibiyle {@link EventState} üzerinden işletilir.</li>
 *   <li><b>PostLoad State Factory:</b> Veritabanından okunduğunda {@link #initEventState()} çağrılarak
 *       ilgili durum nesnesi ayağa kaldırılır.</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "events")
@SQLDelete(sql = "UPDATE events SET is_deleted = true WHERE id = ?")
@SQLRestriction("is_deleted = false")
public class Event extends BaseEntity {

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "venue_id")
    private UUID venueId;

    @Column(name = "venue_name")
    private String venueName;

    @Column(name = "venue_address", columnDefinition = "TEXT")
    private String venueAddress;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "date", nullable = false)
    private LocalDateTime date;

    @Column(name = "end_date", nullable = false)
    private LocalDateTime endDate;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "event_details", columnDefinition = "jsonb")
    private EventMetadataDto eventDetails;

    @Builder.Default
    @Column(name = "is_verified", nullable = false)
    private boolean isVerified = false;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private EventStatus status = EventStatus.DRAFT;

    /**
     * Etkinlik durum makinesi nesnesi (JPA tarafından kalıcı hale getirilmez, @Transient).
     */
    @Transient
    private EventState state;

    /**
     * JPA veritabanından nesne yüklendikten sonra durum makinesi nesnesini başlatır.
     */
    @PostLoad
    public void initEventState() {
        if (this.status != null) {
            this.state = EventStateFactory.from(this.status);
        }
    }

    /**
     * Aktif durum nesnesini döner; eğer henüz başlatılmamışsa fabrika üzerinden üretir.
     *
     * @return aktif {@link EventState} nesnesi
     */
    public EventState getState() {
        if (this.state == null) {
            initEventState();
        }
        return this.state;
    }

    /**
     * Etkinliğin durumunu yeni bir duruma geçirir ve senkronize olarak veritabanı enum kolonunu günceller.
     *
     * @param newState geçiş yapılacak yeni durum nesnesi
     */
    public void transitionTo(EventState newState) {
        this.state = newState;
        this.status = newState.getStatus();
    }

    /**
     * Etkinliği yayınlar (DRAFT -> PUBLISHED).
     */
    public void publish() {
        getState().publish(this);
    }

    /**
     * Etkinliği askıya alır (PUBLISHED -> SUSPENDED).
     *
     * @param reason askıya alma gerekçesi
     */
    public void suspend(String reason) {
        getState().suspend(this, reason);
    }

    /**
     * Askıdaki etkinliği tekrar yayına alır (SUSPENDED -> PUBLISHED).
     */
    public void resume() {
        getState().resume(this);
    }

    /**
     * Etkinliği iptal eder (DRAFT / PUBLISHED / SUSPENDED -> CANCELLED).
     *
     * @param reason iptal gerekçesi
     */
    public void cancel(String reason) {
        getState().cancel(this, reason);
    }

    /**
     * Etkinliği tamamlar (PUBLISHED -> COMPLETED).
     */
    public void complete() {
        getState().complete(this);
    }
}
