package com.eyyupcankat.ticketreservation.pricing.strategy;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("EarlyBirdPricingStrategy Unit Tests")
class EarlyBirdPricingStrategyTest {

    private EarlyBirdPricingStrategy strategy;

    @BeforeEach
    void setUp() {
        strategy = new EarlyBirdPricingStrategy();
    }

    @Test
    @DisplayName("Strategy type should be EARLY_BIRD")
    void shouldReturnEarlyBirdStrategyType() {
        assertThat(strategy.getStrategyType()).isEqualTo(PricingStrategyType.EARLY_BIRD);
    }

    @Test
    @DisplayName("GIVEN event date > 30 days away WHEN calculatePrice called THEN apply 20% discount")
    void shouldApplyTwentyPercentDiscountWhenMoreThanThirtyDays() {
        LocalDateTime purchaseTime = LocalDateTime.of(2026, 1, 1, 10, 0);
        LocalDateTime eventDate = LocalDateTime.of(2026, 2, 5, 20, 0); // 35 days away

        PricingContext context = PricingContext.builder()
                .basePrice(BigDecimal.valueOf(100.00))
                .eventDate(eventDate)
                .purchaseTime(purchaseTime)
                .build();

        BigDecimal price = strategy.calculatePrice(context);

        // 100.00 * 0.80 = 80.00
        assertThat(price).isEqualByComparingTo(BigDecimal.valueOf(80.00));
        assertThat(price.scale()).isEqualTo(2);
    }

    @Test
    @DisplayName("GIVEN event date exactly 30 days away WHEN calculatePrice called THEN return base price without discount")
    void shouldNotApplyDiscountWhenExactlyThirtyDaysAway() {
        LocalDateTime purchaseTime = LocalDateTime.of(2026, 1, 1, 10, 0);
        LocalDateTime eventDate = LocalDateTime.of(2026, 1, 31, 20, 0); // Exactly 30 days away

        PricingContext context = PricingContext.builder()
                .basePrice(BigDecimal.valueOf(100.00))
                .eventDate(eventDate)
                .purchaseTime(purchaseTime)
                .build();

        BigDecimal price = strategy.calculatePrice(context);

        assertThat(price).isEqualByComparingTo(BigDecimal.valueOf(100.00));
    }

    @Test
    @DisplayName("GIVEN event date < 30 days away WHEN calculatePrice called THEN return base price without discount")
    void shouldNotApplyDiscountWhenLessThanThirtyDaysAway() {
        LocalDateTime purchaseTime = LocalDateTime.of(2026, 1, 1, 10, 0);
        LocalDateTime eventDate = LocalDateTime.of(2026, 1, 15, 20, 0); // 14 days away

        PricingContext context = PricingContext.builder()
                .basePrice(BigDecimal.valueOf(250.00))
                .eventDate(eventDate)
                .purchaseTime(purchaseTime)
                .build();

        BigDecimal price = strategy.calculatePrice(context);

        assertThat(price).isEqualByComparingTo(BigDecimal.valueOf(250.00));
    }

    @ParameterizedTest
    @CsvSource({
            "100.00, 31, 80.00",
            "150.00, 45, 120.00",
            "99.99, 40, 79.99",
            "333.33, 60, 266.66",
            "50.00, 10, 50.00",
            "200.00, 30, 200.00"
    })
    @DisplayName("calculatePrice: Rounding and discount accuracy verification")
    void shouldCalculateAccurateDiscountedPriceWithRounding(double base, long daysAway, double expected) {
        LocalDateTime purchaseTime = LocalDateTime.of(2026, 1, 1, 10, 0);
        LocalDateTime eventDate = purchaseTime.plusDays(daysAway);

        PricingContext context = PricingContext.builder()
                .basePrice(BigDecimal.valueOf(base))
                .eventDate(eventDate)
                .purchaseTime(purchaseTime)
                .build();

        BigDecimal price = strategy.calculatePrice(context);

        assertThat(price).isEqualByComparingTo(BigDecimal.valueOf(expected));
    }

    @Test
    @DisplayName("calculatePrice: Throws exception when context is invalid")
    void shouldThrowExceptionWhenContextIsInvalid() {
        PricingContext context = PricingContext.builder()
                .basePrice(null)
                .build();

        assertThatThrownBy(() -> strategy.calculatePrice(context))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.INVALID_PRICING_CONTEXT);
    }
}

