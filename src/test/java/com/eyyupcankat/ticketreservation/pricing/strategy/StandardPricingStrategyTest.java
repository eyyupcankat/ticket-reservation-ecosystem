package com.eyyupcankat.ticketreservation.pricing.strategy;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("StandardPricingStrategy Unit Tests")
class StandardPricingStrategyTest {

    private StandardPricingStrategy strategy;

    @BeforeEach
    void setUp() {
        strategy = new StandardPricingStrategy();
    }

    @Test
    @DisplayName("Strategy type should be STANDARD")
    void shouldReturnStandardStrategyType() {
        assertThat(strategy.getStrategyType()).isEqualTo(PricingStrategyType.STANDARD);
    }

    @ParameterizedTest
    @ValueSource(doubles = { 100.0, 250.50, 49.99, 1250.00 })
    @DisplayName("calculatePrice: Returns exact base price with 2 decimal places")
    void shouldReturnExactBasePrice(double price) {
        BigDecimal basePrice = BigDecimal.valueOf(price);
        PricingContext context = PricingContext.builder()
                .basePrice(basePrice)
                .eventDate(LocalDateTime.now().plusDays(10))
                .occupancyRate(0.50)
                .build();

        BigDecimal calculatedPrice = strategy.calculatePrice(context);

        assertThat(calculatedPrice).isEqualByComparingTo(basePrice);
        assertThat(calculatedPrice.scale()).isEqualTo(2);
    }

    @Test
    @DisplayName("calculatePrice: Throws exception when base price is null")
    void shouldThrowExceptionWhenBasePriceIsNull() {
        PricingContext context = PricingContext.builder()
                .basePrice(null)
                .build();

        assertThatThrownBy(() -> strategy.calculatePrice(context))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.INVALID_PRICING_CONTEXT);
    }

    @Test
    @DisplayName("calculatePrice: Throws exception when base price is negative")
    void shouldThrowExceptionWhenBasePriceIsNegative() {
        PricingContext context = PricingContext.builder()
                .basePrice(BigDecimal.valueOf(-10.00))
                .build();

        assertThatThrownBy(() -> strategy.calculatePrice(context))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.INVALID_PRICING_CONTEXT);
    }
}

