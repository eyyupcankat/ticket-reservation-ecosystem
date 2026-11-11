package com.eyyupcankat.ticketreservation.pricing.strategy;

import java.math.BigDecimal;

/**
 * Bilet fiyatlandırma algoritmaları için strateji sözleşmesi (Strategy Pattern Interface).
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * <ul>
 *   <li><b>Open-Closed Principle (OCP):</b> Yeni bir fiyatlandırma kuralı (örneğin son dakika indirimi,
 *       öğrenci indirimi, VIP katsayısı) eklendiğinde mevcut kodları değiştirmeden sadece yeni bir
 *       {@code PricingStrategy} implementasyonu eklenmesi yeterlidir.</li>
 *   <li><b>Single Responsibility Principle (SRP):</b> Fiyat hesaplama matematiği Controller ve Service
 *       katmanlarından tamamen izole edilir.</li>
 * </ul>
 */
public interface PricingStrategy {

    /**
     * Verilen bağlam bilgisine (PricingContext) göre dinamik bilet fiyatını hesaplar.
     *
     * @param context fiyatlandırma bağlamı (baz fiyat, etkinlik tarihi, doluluk oranı vb.)
     * @return kuruş hassasiyetinde hesaplanmış nihai bilet fiyatı (BigDecimal, scale 2)
     */
    BigDecimal calculatePrice(PricingContext context);

    /**
     * Bu stratejinin temsil ettiği {@link PricingStrategyType} türünü döner.
     *
     * @return strateji tipi enum değeri
     */
    PricingStrategyType getStrategyType();
}

