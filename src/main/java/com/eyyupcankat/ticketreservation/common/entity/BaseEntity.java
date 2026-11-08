package com.eyyupcankat.ticketreservation.common.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Tüm domain entity'leri için kurumsal temel sınıf (Base Entity).
 *
 * <p><b>Mimarideki Amacı ve Önemi:</b>
 * Sistemdeki tüm entity'lerde ortak olan ID, oluşturulma/güncellenme zamanları,
 * denetim (audit - created_by, last_modified_by) ve yumuşak silme (soft delete - is_deleted)
 * alanlarını tek merkezden yönetir.
 *
 * <p><b>JPA Auditing Entegrasyonu:</b>
 * {@link EntityListeners(AuditingEntityListener.class)} ile donatılmış olup,
 * {@link CreatedDate}, {@link LastModifiedDate}, {@link CreatedBy} ve {@link LastModifiedBy}
 * anotasyonları sayesinde Spring Data JPA ve {@link com.eyyupcankat.ticketreservation.common.auditing.AuditorAwareImpl}
 * üzerinden dinamik kullanıcı atamalarını otomatik gerçekleştirir.
 */
@Getter
@Setter
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class BaseEntity implements Serializable {

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @CreatedBy
    @Column(name = "created_by", updatable = false)
    private String createdBy;

    @LastModifiedBy
    @Column(name = "last_modified_by")
    private String lastModifiedBy;

    @Column(name = "is_deleted", nullable = false)
    private Boolean isDeleted = false;

    /**
     * JPA Yaşam Döngüsü Kancası (Lifecycle Hook).
     * Entity veritabanına ilk kez eklenmeden hemen önce çalışır.
     * JPA Auditing mekanizmasının devre dışı olduğu veya entity'nin bağımsız
     * nesne olarak oluşturulduğu test/görev senaryolarında güvenli varsayılanları (fail-safe) atar.
     */
    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        if (this.updatedAt == null) {
            this.updatedAt = now;
        }
        if (this.isDeleted == null) {
            this.isDeleted = false;
        }
        if (this.createdBy == null) {
            this.createdBy = "system";
        }
        if (this.lastModifiedBy == null) {
            this.lastModifiedBy = "system";
        }
    }

    /**
     * JPA Yaşam Döngüsü Kancası (Lifecycle Hook).
     * Entity güncellenmeden hemen önce çalışır.
     * Auditing'in aktif olmadığı veya alanın boş kaldığı durumlarda güvenli varsayılan atar.
     */
    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
        if (this.lastModifiedBy == null) {
            this.lastModifiedBy = "system";
        }
    }
}
