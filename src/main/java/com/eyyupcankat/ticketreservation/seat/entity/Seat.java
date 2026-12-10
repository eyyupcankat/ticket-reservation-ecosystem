package com.eyyupcankat.ticketreservation.seat.entity;

import com.eyyupcankat.ticketreservation.common.entity.BaseEntity;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.state.SeatState;
import com.eyyupcankat.ticketreservation.seat.state.SeatStateFactory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.PostLoad;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Bir etkinliğe tahsis edilmiş bağımsız bir koltuğu temsil eder.
 *
 * <p><b>Mimari Prensipler:</b>
 * <ul>
 *   <li><b>State Pattern Entegrasyonu:</b> Koltuk durum geçişleri (AVAILABLE, LOCKED, SOLD, BLOCKED)
 *       doğrudan {@link SeatState} üzerinden State Pattern ile yönetilir.</li>
 *   <li><b>PostLoad State Factory:</b> JPA veritabanından koltuk yüklendiğinde {@link #initSeatState()}
 *       çalışarak uygun State nesnesini ayağa kaldırır.</li>
 *   <li><b>Optimistic Locking (@Version):</b> Yüksek eşzamanlı rezervasyon yarışlarında (race condition)
 *       çift rezervasyonu (double booking) engellemek amacıyla sürüm kontrolü yapılır.</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "seats")
public class Seat extends BaseEntity {

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "seat_code", nullable = false)
    private String seatCode;

    @Column(name = "price", nullable = false)
    private BigDecimal price;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private SeatStatus status = SeatStatus.AVAILABLE;

    /**
     * Optimistic Locking Version.
     * Binlerce kullanıcının aynı koltuğu eşzamanlı satın almaya çalışması durumundaki yarışları engeller.
     */
    @Version
    @Column(name = "version")
    private Long version;

    /**
     * Koltuğu 10 dakikalığına geçici rezerve eden kullanıcının tekil ID'si.
     * Koltuk AVAILABLE veya SOLD olduğunda null değerini alır.
     */
    @Column(name = "locked_by")
    private UUID lockedBy;

    /**
     * Geçici kilidin (Hold Lock) sona ereceği zaman damgası (TTL sonu).
     * Bu süre dolduğunda koltuk lazy expiration veya periyodik scheduler ile boşa çıkarılır.
     */
    @Column(name = "lock_expires_at")
    private Instant lockExpiresAt;

    /**
     * Koltuk durum makinesi nesnesi (JPA tarafından kalıcı hale getirilmez, @Transient).
     */
    @Transient
    private SeatState state;

    /**
     * JPA veritabanından nesne yüklendikten sonra durum makinesi nesnesini başlatır.
     */
    @PostLoad
    public void initSeatState() {
        if (this.status != null) {
            this.state = SeatStateFactory.from(this.status);
        }
    }

    /**
     * Mevcut durum nesnesini döner; eğer henüz başlatılmamışsa fabrika üzerinden üretir.
     *
     * @return aktif {@link SeatState} nesnesi
     */
    public SeatState getState() {
        if (this.state == null) {
            initSeatState();
        }
        return this.state;
    }

    /**
     * Koltuğun durumunu yeni bir duruma geçirir ve senkronize olarak veritabanı enum kolonunu günceller.
     *
     * @param newState geçiş yapılacak yeni durum nesnesi
     */
    public void transitionTo(SeatState newState) {
        this.state = newState;
        this.status = newState.getStatus();
    }

    /**
     * Koltuğun üzerindeki geçici kilidin süresinin dolup dolmadığını denetler (Lazy Expiration Check).
     *
     * <p>Bu metot, 60 saniyelik arka plan poller'ını beklemeden, kilit süresi dolmuş bir koltuğun
     * anında tespit edilip yeni kullanıcıya tahsis edilebilmesini (sıfır gecikme) sağlar.
     *
     * @return kilit süresi geçmişse {@code true}, kilit geçerliyse veya süre yoksa {@code false}
     */
    public boolean isLockExpired() {
        return this.lockExpiresAt != null && this.lockExpiresAt.isBefore(Instant.now());
    }

    /**
     * Koltuğu belirli bir kullanıcı adına belirli bir süreye kadar kilitler (AVAILABLE -> LOCKED).
     *
     * @param userId    kilitleyen kullanıcının UUID'si
     * @param expiresAt kilidin sona ereceği zaman damgası
     */
    public void lock(UUID userId, Instant expiresAt) {
        getState().lock(this);
        this.lockedBy = userId;
        this.lockExpiresAt = expiresAt;
    }

    /**
     * Koltuğu kilitler (AVAILABLE -> LOCKED).
     */
    public void lock() {
        getState().lock(this);
    }

    /**
     * Koltuğun kilidini kaldırır (LOCKED -> AVAILABLE) ve kilit sahipliğini temizler.
     */
    public void releaseLock() {
        getState().releaseLock(this);
        this.lockedBy = null;
        this.lockExpiresAt = null;
    }

    /**
     * Koltuğu satar (LOCKED -> SOLD) ve kilit sahipliğini temizler.
     */
    public void sell() {
        getState().sell(this);
        this.lockedBy = null;
        this.lockExpiresAt = null;
    }

    /**
     * Koltuğu bloke eder (AVAILABLE -> BLOCKED).
     */
    public void block() {
        getState().block(this);
    }

    /**
     * Koltuğun blokesini kaldırır (BLOCKED -> AVAILABLE).
     */
    public void unblock() {
        getState().unblock(this);
    }

    /**
     * Bilet iadesi sonucunda satılmış koltuğu kontrollü olarak serbest bırakır ({@code SOLD -> AVAILABLE})
     * ve varsa artık kilit sahipliği bilgilerini ({@code lockedBy}, {@code lockExpiresAt}) temizler.
     *
     * <p><b>Mimarideki Rolü ve Akış:</b>
     * Durum geçişini {@link SeatState#releaseForRefund(Seat)} metoduna delege eder. Koltuk
     * {@code SOLD} durumunda değilse ilgili durum sınıfı fail-secure olarak
     * {@code INVALID_SEAT_STATE_TRANSITION} istisnası fırlatır ve koltuk alanları değiştirilmez.
     */
    public void releaseForRefund() {
        getState().releaseForRefund(this);
        this.lockedBy = null;
        this.lockExpiresAt = null;
    }
}
