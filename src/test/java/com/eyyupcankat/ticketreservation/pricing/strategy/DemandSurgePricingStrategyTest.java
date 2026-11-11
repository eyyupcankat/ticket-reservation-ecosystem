package com.eyyupcankat.ticketreservation.pricing.strategy;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("DemandSurgePricingStrategy Unit Tests")
class DemandSurgePricingStrategyTest {

    private DemandSurgePricingStrategy strategy;

    @BeforeEach
    void setUp() {
        strategy = new DemandSurgePricingStrategy();
    }

    @Test
    @DisplayName("Strategy type should be DEMAND_SURGE")
    void shouldReturnDemandSurgeStrategyType() {
        assertThat(strategy.getStrategyType()).isEqualTo(PricingStrategyType.DEMAND_SURGE);
    }

    @Test
    @DisplayName("GIVEN occupancy rate > 80% WHEN calculatePrice called THEN apply 25% surge increase")
    void shouldApplyTwentyFivePercentSurgeWhenOccupancyGreaterThanEightyPercent() {
        PricingContext context = PricingContext.builder()
                .basePrice(BigDecimal.valueOf(100.00))
                .occupancyRate(0.85) // 85% occupancy
                .build();

        BigDecimal price = strategy.calculatePrice(context);

        // 100.00 * 1.25 = 125.00
        assertThat(price).isEqualByComparingTo(BigDecimal.valueOf(125.00));
        assertThat(price.scale()).isEqualTo(2);
    }

    @Test
    @DisplayName("GIVEN occupancy rate exactly 80% WHEN calculatePrice called THEN return base price without surge")
    void shouldNotApplySurgeWhenOccupancyExactlyEightyPercent() {
        PricingContext context = PricingContext.builder()
                .basePrice(BigDecimal.valueOf(100.00))
                .occupancyRate(0.80) // 80% occupancy boundary
                .build();

        BigDecimal price = strategy.calculatePrice(context);

        assertThat(price).isEqualByComparingTo(BigDecimal.valueOf(100.00));
    }

    @Test
    @DisplayName("GIVEN occupancy rate < 80% WHEN calculatePrice called THEN return base price without surge")
    void shouldNotApplySurgeWhenOccupancyLessThanEightyPercent() {
        PricingContext context = PricingContext.builder()
                .basePrice(BigDecimal.valueOf(200.00))
                .occupancyRate(0.50) // 50% occupancy
                .build();

        BigDecimal price = strategy.calculatePrice(context);

        assertThat(price).isEqualByComparingTo(BigDecimal.valueOf(200.00));
    }

    @ParameterizedTest
    @CsvSource({
            "100.00, 0.81, 125.00",
            "100.00, 81.0, 125.00",
            "100.00, 0.80, 100.00",
            "100.00, 80.0, 100.00",
            "200.00, 0.95, 250.00",
            "99.99, 0.90, 124.99",
            "50.00, 0.30, 50.00"
    })
    @DisplayName("calculatePrice: Rounding and surge accuracy with fractional and percentage inputs")
    void shouldCalculateAccurateSurgePriceWithRounding(double base, double occupancy, double expected) {
        PricingContext context = PricingContext.builder()
                .basePrice(BigDecimal.valueOf(base))
                .occupancyRate(occupancy)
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

