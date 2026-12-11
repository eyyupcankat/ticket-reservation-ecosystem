package com.eyyupcankat.ticketreservation.user.entity;

import com.eyyupcankat.ticketreservation.common.entity.BaseEntity;
import com.eyyupcankat.ticketreservation.payment.enums.SubMerchantType;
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

    /**
     * Ödeme sağlayıcısı (Iyzico Marketplace) tarafından organizatöre atanan benzersiz alt üye işyeri (Sub-Merchant) anahtarı.
     * Bilet satışlarında hakediş yönlendirmesi için kullanılır; güvenlik amacıyla dış API yanıtlarında gizlenir.
     */
    @Column(name = "sub_merchant_key", unique = true)
    private String subMerchantKey;

    /**
     * Organizatörün alt üye işyeri tüzel kişilik tipi (bireysel, şahıs şirketi veya sermaye şirketi).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "sub_merchant_type", length = 30)
    private SubMerchantType subMerchantType;

    /**
     * KYC doğrulaması sırasında alınan kimlik veya vergi numarasının maskelenmiş gösterimi (örn. *******1234).
     */
    @Column(name = "identity_masked", length = 20)
    private String identityMasked;

    /**
     * Organizatörün hakediş ödemelerinin aktarılacağı IBAN bilgisinin maskelenmiş gösterimi.
     */
    @Column(name = "iban_masked", length = 34)
    private String ibanMasked;

    /**
     * Organizatörün hakediş (payout) ödemelerinin yönetici veya dolandırıcılık önleme mekanizması tarafından
     * dondurulup dondurulmadığını belirtir.
     */
    @Builder.Default
    @Column(name = "is_payout_frozen", nullable = false)
    private boolean isPayoutFrozen = false;
}
