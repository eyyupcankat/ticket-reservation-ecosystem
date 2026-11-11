package com.eyyupcankat.ticketreservation.pricing.strategy;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Standart/Baz fiyatlandırma stratejisi uygulaması (Standard Pricing Strategy).
 *
 * <p><b>Hesaplama Kuralı:</b>
 * Koltuğun taban fiyatını (basePrice) herhangi bir indirim veya artış çarpanı uygulamadan,
 * 2 ondalık basamak ve {@link RoundingMode#HALF_UP} yuvarlama kuralıyla döner.
 */
@Slf4j
@Component
public class StandardPricingStrategy implements PricingStrategy {

    @Override
    public BigDecimal calculatePrice(PricingContext context) {
        context.validate();
        BigDecimal price = context.getBasePrice().setScale(2, RoundingMode.HALF_UP);
        log.debug("StandardPricingStrategy applied. Calculated price: [{}] for basePrice: [{}]", price, context.getBasePrice());
        return price;
    }

    @Override
    public PricingStrategyType getStrategyType() {
        return PricingStrategyType.STANDARD;
    }
}

