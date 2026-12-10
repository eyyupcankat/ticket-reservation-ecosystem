package com.eyyupcankat.ticketreservation.ticket.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/**
 * Bilet satın alma isteği için veri transfer nesnesi (DTO).
 *
 * <p><b>Güvenlik ve Fiyat Manipülasyonu Koruması (Price Tampering Prevention):</b>
 * Bilet fiyatı ve fiyatlandırma stratejisi istemciden kasıtlı olarak kabul edilmez.
 * Sunucu, koltuğun taban fiyatını ve salonun güncel doluluk/tarih metriklerini veritabanından
 * doğrulayarak dinamik fiyatı güvenli biçimde kendisi hesaplar.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TicketPurchaseRequestDto {

    /**
     * Bileti satın alan kullanıcının UUID kimliği (Controller/Service katmanında JWT kimliği ile çapraz doğrulanır).
     */
    @NotNull(message = "User ID is required")
    private UUID userId;

    /**
     * Satın alınacak ve önceden kullanıcı adına kilitlenmiş (LOCKED) koltuğun UUID kimliği.
     */
    @NotNull(message = "Seat ID is required")
    private UUID seatId;

    /**
     * Koltuğun bağlı olduğu etkinliğin UUID kimliği.
     */
    @NotNull(message = "Event ID is required")
    private UUID eventId;

    /**
     * Ödeme sağlayıcısı (Iyzico) tarafından tokenize edilmiş tek kullanımlık veya kayıtlı kart belirteci.
     * PCI-DSS uyumluluğu gereği ham kart numarası/CVV asla bu API'ye iletilmez.
     */
    @NotBlank(message = "Card token is required")
    private String cardToken;

    /**
     * Ödeme para birimi kodu (opsiyonel; null veya boş gönderildiğinde varsayılan olarak {@code "TRY"} döner).
     */
    @Builder.Default
    private String currency = "TRY";

    /**
     * Para birimi kodunu null/blank güvenli şekilde döner.
     * JSON payload'ında {@code "currency": null} veya boş metin gönderilse dahi varsayılan {@code "TRY"} korunur.
     *
     * @return geçerli para birimi kodu veya varsayılan {@code "TRY"}
     */
    public String getCurrency() {
        return (currency == null || currency.isBlank()) ? "TRY" : currency;
    }
}
