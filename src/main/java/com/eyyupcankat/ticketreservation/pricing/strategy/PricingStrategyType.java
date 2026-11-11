package com.eyyupcankat.ticketreservation.pricing.strategy;

/**
 * Bilet fiyatlandırma stratejisi türlerini tanımlayan enum (Strategy Pattern).
 *
 * <p><b>Mimarideki Rolü:</b>
 * Etkinlik ve koltuk fiyatlarının dinamik piyasa koşullarına göre esnek ve
 * Open-Closed prensibine (OCP) uygun şekilde hesaplanmasını sağlar.
 */
public enum PricingStrategyType {

    /**
     * Sabit/Baz fiyatlandırma stratejisi. Herhangi bir dinamik katsayı uygulamaz.
     */
    STANDARD,

    /**
     * Erken rezervasyon stratejisi. Etkinliğe 30 günden fazla süre varsa %20 indirim uygular.
     */
    EARLY_BIRD,

    /**
     * Talep patlaması (Surge Pricing) stratejisi. Salon doluluk oranı %80'i aştığında %25 dinamik fiyat artışı uygular.
     */
    DEMAND_SURGE
}

