package com.eyyupcankat.ticketreservation.user.entity;

import com.eyyupcankat.ticketreservation.common.entity.BaseEntity;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

/**
 * Represents a user or organizer in the system.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "users")
@SQLDelete(sql = "UPDATE users SET is_deleted = true WHERE id = ?")
@SQLRestriction("is_deleted = false")
public class User extends BaseEntity {

    @Column(name = "email", nullable = false, unique = true)
    private String email;

    @Column(name = "password", nullable = false)
    private String password;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false)
    private Role role;

    @Column(name = "name")
    private String name;

    @Column(name = "phone_number")
    private String phoneNumber;

    @Builder.Default
    @Column(name = "is_verified", nullable = false)
    private boolean isVerified = false;

    /**
     * Hesabın sistem yöneticisi (ADMIN) tarafından askıya alınıp alınmadığını belirtir.
     * {@code true} ise kullanıcının oturum açması ve korumalı kaynaklara erişimi engellenir.
     */
    @Builder.Default
    @Column(name = "is_suspended", nullable = false)
    private boolean isSuspended = false;
}
