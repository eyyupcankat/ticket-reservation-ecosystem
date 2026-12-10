package com.eyyupcankat.ticketreservation.ticket.entity;

import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * Transactional Outbox desenini (Dual-Write Güvenliği) uygulayan veritabanı varlığı.
 *
 * <p><b>Mimarideki Rolü ve Yaşam Döngüsü:</b>
 * <ul>
 *   <li><b>Atomik Kayıt:</b> İş servisleri (örn. Bilet Satın Alma, İade, 2FA OTP) domain değişikliğini
 *       ve bu {@code OutboxEvent} kaydını aynı PostgreSQL transaction'ı içinde yazar. Böylece
 *       veritabanı commit edilip Kafka çöktüğünde olay kaybı yaşanmaz.</li>
 *   <li><b>Önceliklendirme (Head-of-Line Blocking Önleme):</b> {@code priority} alanı sayesinde
 *       2FA OTP gibi zamana duyarlı kritik olaylar (örn. {@code priority = 10}), binlerce standart
 *       bilet bildiriminin ({@code priority = 0}) önüne geçerek beklemeksizin Kafka'ya aktarılır.</li>
 *   <li><b>Exponential Backoff &amp; Hata İzleme:</b> Geçici Kafka/ağ kesintilerinde {@code retryCount}
 *       artırılır, {@code nextRetryAt} geleceğe ötelenir ve hata özeti {@code lastError} alanına yazılır.
 *       Maksimum deneme aşıldığında kayıt {@link OutboxStatus#FAILED} statüsüne alınır.</li>
 *   <li><b>UTC Zaman Güvenliği ({@link Instant}):</b> Tüm zaman damgaları ({@code createdAt},
 *       {@code nextRetryAt}, {@code processedAt}) PostgreSQL {@code TIMESTAMP WITH TIME ZONE}
 *       kolonlarıyla birebir uyumlu olacak şekilde {@link Instant} olarak tutulur; dağıtık
 *       sunucular arası saat dilimi kayması önlenir.</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "outbox_events")
public class OutboxEvent implements Serializable {

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "aggregate_type", nullable = false, length = 50)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;

    // DB'de domain olay adını ("TicketPurchasedEvent") saklamak, Java'da ise tip güvenliği sağlamak için özel converter kullanılır.
    @Convert(converter = OutboxEventTypeConverter.class)
    @Column(name = "event_type", nullable = false, length = 100)
    private OutboxEventType eventType;

    @Column(name = "payload_json", nullable = false, columnDefinition = "TEXT")
    private String payloadJson;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 50)
    private OutboxStatus status = OutboxStatus.PENDING;

    /**
     * Olay önceliği (yüksek değer daha önce işlenir; standart olaylar: 0, kritik OTP olayları: 10).
     */
    @Builder.Default
    @Column(name = "priority", nullable = false)
    private Integer priority = 0;

    /**
     * Başarısız Kafka yayınlama denemelerinin sayacı.
     */
    @Builder.Default
    @Column(name = "retry_count", nullable = false)
    private Integer retryCount = 0;

    /**
     * Exponential backoff sonrası olayın yeniden denenebileceği en erken UTC zaman damgası.
     * {@code null} ise olay bekletilmeksizin ilk poller döngüsünde işlenmeye hazırdır.
     */
    @Column(name = "next_retry_at")
    private Instant nextRetryAt;

    /**
     * Son başarısız Kafka gönderim denemesinde yakalanan hata mesajı.
     */
    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    /**
     * Olayın Kafka broker'ı tarafından onaylanıp {@link OutboxStatus#SENT} statüsüne geçirildiği UTC zamanı.
     */
    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Kayıt veritabanına ilk kez yazılmadan önce zorunlu varsayılan değerlerin
     * (UTC {@code createdAt}, {@code PENDING} statüsü, {@code priority = 0}, {@code retryCount = 0})
     * eksiksiz atanmasını garanti eder.
     */
    @PrePersist
    protected void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
        if (this.status == null) {
            this.status = OutboxStatus.PENDING;
        }
        if (this.priority == null) {
            this.priority = 0;
        }
        if (this.retryCount == null) {
            this.retryCount = 0;
        }
    }
}
