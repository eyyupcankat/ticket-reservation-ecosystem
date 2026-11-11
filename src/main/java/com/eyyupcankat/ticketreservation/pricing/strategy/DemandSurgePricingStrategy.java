package com.eyyupcankat.ticketreservation.pricing.strategy;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Talep patlaması dinamik fiyatlandırma stratejisi (Demand Surge Pricing Strategy).
 *
 * <p><b>Hesaplama Kuralı:</b>
 * <ul>
 *   <li>Salon doluluk oranı <b>%80'in üzerindeyse</b> ({@code occupancyRate > 0.80}),
 *       taban fiyata %25 dinamik artış katsayısı uygulanır (fiyat = {@code basePrice * 1.25}).</li>
 *   <li>Doluluk oranı %80 veya daha az ise standart taban fiyat geçerlidir.</li>
 *   <li>Tüm hesaplamalar kuruş hassasiyetinde 2 ondalık basamak ve {@link RoundingMode#HALF_UP} ile yuvarlanır.</li>
 * </ul>
 */
@Slf4j
@Component
public class DemandSurgePricingStrategy implements PricingStrategy {

    private static final BigDecimal SURGE_MULTIPLIER = BigDecimal.valueOf(1.25);
    private static final double SURGE_OCCUPANCY_THRESHOLD = 0.80;

    @Override
    public BigDecimal calculatePrice(PricingContext context) {
        context.validate();

        double occupancyRate = context.getNormalizedOccupancyRate();
        BigDecimal basePrice = context.getBasePrice();

        if (occupancyRate > SURGE_OCCUPANCY_THRESHOLD) {
            BigDecimal surgePrice = basePrice.multiply(SURGE_MULTIPLIER).setScale(2, RoundingMode.HALF_UP);
            log.info("DemandSurge (+25%) applied. Occupancy rate: [{}%]. Final price: [{}] (Base: [{}])",
                    occupancyRate * 100, surgePrice, basePrice);
            return surgePrice;
        }

        log.debug("DemandSurge condition not met. Occupancy rate: [{}%] <= [{}%]. Standard price applied: [{}]",
                occupancyRate * 100, SURGE_OCCUPANCY_THRESHOLD * 100, basePrice);
        return basePrice.setScale(2, RoundingMode.HALF_UP);
    }

    @Override
    public PricingStrategyType getStrategyType() {
        return PricingStrategyType.DEMAND_SURGE;
    }
}

