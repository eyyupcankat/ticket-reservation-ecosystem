package com.eyyupcankat.ticketreservation.pricing.strategy;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import lombok.Builder;
import lombok.Getter;
import lombok.ToString;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * Dinamik fiyatlandırma stratejilerinin ihtiyaç duyduğu bağlamsal verileri (Context) taşıyan nesne.
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * Strategy Pattern tasarımında her strateji algoritması farklı parametrelere (örneğin etkinliğe kalan gün,
 * salon doluluk oranı vb.) ihtiyaç duyabilir. Strateji arayüzünün imzasını her yeni parametre için
 * değiştirmemek (Open-Closed Principle) adına tüm bağlamsal değişkenler bu nesne içerisinde kapsüllenir.
 */
@Getter
@ToString
@Builder
public class PricingContext {

    /**
     * Koltuğun veya kategorinin taban/baz fiyatı.
     */
    private final BigDecimal basePrice;

    /**
     * Etkinliğin gerçekleşeceği tarih ve saat.
     */
    private final LocalDateTime eventDate;

    /**
     * Etkinlik salonunun anlık doluluk oranı.
     * Örneğin 0.85 veya 85.0 (%85 doluluk anlamına gelir).
     */
    private final Double occupancyRate;

    /**
     * Fiyat hesaplamasının veya bilet satın alma talebinin yapıldığı anın zaman damgası.
     */
    @Builder.Default
    private final LocalDateTime purchaseTime = LocalDateTime.now();

    /**
     * Etkinlik tarihine kalan tam gün sayısını hesaplar.
     *
     * @return kalan gün sayısı (eğer etkinlik geçmişteyse veya aynı günse sıfır ya da negatif dönebilir)
     */
    public long getDaysUntilEvent() {
        if (eventDate == null) {
            return 0L;
        }
        LocalDateTime effectivePurchaseTime = purchaseTime != null ? purchaseTime : LocalDateTime.now();
        return ChronoUnit.DAYS.between(effectivePurchaseTime.toLocalDate(), eventDate.toLocalDate());
    }

    /**
     * Doluluk oranını normalize edilmiş kesirli oran (0.0 ile 1.0 arası) olarak döner.
     * Örneğin %85 doluluk için hem 85.0 hem de 0.85 girilse güvenle 0.85 döner (Defensive Programming).
     *
     * @return normalize edilmiş doluluk oranı (0.0 - 1.0)
     */
    public double getNormalizedOccupancyRate() {
        if (occupancyRate == null) {
            return 0.0;
        }
        if (occupancyRate > 1.0) {
            return occupancyRate / 100.0;
        }
        return Math.max(0.0, occupancyRate);
    }

    /**
     * Bağlam nesnesinin geçerliliğini denetler. Baz fiyat negatif veya null olamaz.
     *
     * @throws BaseException fail-secure istisna fırlatılır
     */
    public void validate() {
        if (basePrice == null) {
            throw new BaseException(MessageType.INVALID_PRICING_CONTEXT, "Base price cannot be null");
        }
        if (basePrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new BaseException(MessageType.INVALID_PRICING_CONTEXT, "Base price cannot be negative");
        }
    }
}

