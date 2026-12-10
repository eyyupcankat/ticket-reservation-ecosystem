package com.eyyupcankat.ticketreservation.ticket.entity;

import com.eyyupcankat.ticketreservation.common.entity.BaseEntity;
import com.eyyupcankat.ticketreservation.payment.enums.PayoutStatus;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Represents a purchased or pending ticket.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "tickets")
public class Ticket extends BaseEntity {

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "seat_id", nullable = false)
    private UUID seatId;

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "purchase_price", nullable = false)
    private BigDecimal purchasePrice;

    /**
     * Etkinlik girişinde (turnike) doğrulama için kullanılan kriptografik QR kod hash'i.
     *
     * <p><b>3 Fazlı Satın Alma Saga'sı ve Nullable Tasarım (V12):</b>
     * Faz 1'de oluşturulan {@code PENDING} biletlerde henüz ödeme alınmadığı için {@code null} bırakılır;
     * yalnızca Faz 3a'da ödeme onaylandıktan sonra üretilir. Benzersizlik kısıtı JPA {@code unique = true}
     * yerine Flyway V12 göçündeki {@code uk_tickets_qr_code_hash} Partial Unique Index'i
     * ({@code WHERE qr_code_hash IS NOT NULL}) tarafından veritabanı seviyesinde yönetilir.
     */
    // V12 partial unique index (WHERE qr_code_hash IS NOT NULL) tekilliği yönettiği için nullable=false/unique=true kaldırıldı.
    @Column(name = "qr_code_hash")
    private String qrCodeHash;

    @Column(name = "payment_trans_id")
    private String paymentTransId;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private TicketStatus status = TicketStatus.PENDING;

    /**
     * Ödeme sağlayıcısı (Iyzico) işlem kalemi (paymentTransactionId) referans kimliği.
     * Marketplace escrow (emanet) onayı ve iade işlemlerinde ilgili kırılımı eşleştirmek için kullanılır.
     */
    @Column(name = "payment_item_trans_id")
    private String paymentItemTransId;

    /**
     * Bilet tutarının organizatöre aktarılma (escrow / hakediş) durumunu belirtir.
     * Varsayılan olarak {@link PayoutStatus#HELD} başlar ve onay sonrası {@link PayoutStatus#APPROVED} olur.
     */
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "payout_status", nullable = false, length = 30)
    private PayoutStatus payoutStatus = PayoutStatus.HELD;

    /**
     * Bilet satış tutarı üzerinden platformun tahsil ettiği komisyon tutarı.
     */
    @Column(name = "platform_commission", precision = 19, scale = 2)
    private BigDecimal platformCommission;

    /**
     * Platform komisyonu düşüldükten sonra organizatöre aktarılacak net hakediş tutarı.
     */
    @Column(name = "organizer_net_amount", precision = 19, scale = 2)
    private BigDecimal organizerNetAmount;

    /**
     * Emanet (escrow) tutarının organizatöre aktarılması için onay verildiği zaman damgası.
     */
    @Column(name = "escrow_approved_at")
    private Instant escrowApprovedAt;

    /**
     * Biletin etkinlik girişinde okutularak kullanıldığı (check-in) zaman damgası.
     */
    @Column(name = "used_at")
    private Instant usedAt;
}
