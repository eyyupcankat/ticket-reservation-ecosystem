package com.eyyupcankat.ticketreservation.pricing.strategy;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Erken rezervasyon dinamik fiyatlandırma stratejisi (Early Bird Pricing Strategy).
 *
 * <p><b>Hesaplama Kuralı:</b>
 * <ul>
 *   <li>Bilet satın alma tarihi ile etkinlik tarihi arasında <b>30 günden fazla</b> süre varsa
 *       ({@code daysUntilEvent > 30}), taban fiyata %20 indirim uygulanır (fiyat = {@code basePrice * 0.80}).</li>
 *   <li>Kalan gün sayısı 30 veya daha az ise standart taban fiyat geçerlidir.</li>
 *   <li>Hesaplamalar kuruş hassasiyetinde 2 ondalık basamak ve {@link RoundingMode#HALF_UP} ile yuvarlanır.</li>
 * </ul>
 */
@Slf4j
@Component
public class EarlyBirdPricingStrategy implements PricingStrategy {

    private static final BigDecimal DISCOUNT_MULTIPLIER = BigDecimal.valueOf(0.80);
    private static final long THRESHOLD_DAYS = 30L;

    @Override
    public BigDecimal calculatePrice(PricingContext context) {
        context.validate();

        long daysUntilEvent = context.getDaysUntilEvent();
        BigDecimal basePrice = context.getBasePrice();

        if (daysUntilEvent > THRESHOLD_DAYS) {
            BigDecimal discountedPrice = basePrice.multiply(DISCOUNT_MULTIPLIER).setScale(2, RoundingMode.HALF_UP);
            log.info("EarlyBird discount (20%) applied. Days remaining: [{}]. Final price: [{}] (Base: [{}])",
                    daysUntilEvent, discountedPrice, basePrice);
            return discountedPrice;
        }

        log.debug("EarlyBird condition not met. Days remaining: [{}] <= [{}]. Standard price applied: [{}]",
                daysUntilEvent, THRESHOLD_DAYS, basePrice);
        return basePrice.setScale(2, RoundingMode.HALF_UP);
    }

    @Override
    public PricingStrategyType getStrategyType() {
        return PricingStrategyType.EARLY_BIRD;
    }
}

