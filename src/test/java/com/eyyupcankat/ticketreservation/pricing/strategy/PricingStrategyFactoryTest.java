package com.eyyupcankat.ticketreservation.pricing.strategy;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("PricingStrategyFactory Unit Tests")
class PricingStrategyFactoryTest {

    private PricingStrategyFactory factory;
    private StandardPricingStrategy standardStrategy;
    private EarlyBirdPricingStrategy earlyBirdStrategy;
    private DemandSurgePricingStrategy demandSurgeStrategy;

    @BeforeEach
    void setUp() {
        standardStrategy = new StandardPricingStrategy();
        earlyBirdStrategy = new EarlyBirdPricingStrategy();
        demandSurgeStrategy = new DemandSurgePricingStrategy();

        factory = new PricingStrategyFactory(List.of(
                standardStrategy,
                earlyBirdStrategy,
                demandSurgeStrategy
        ));
    }

    @Test
    @DisplayName("GIVEN STANDARD type WHEN getStrategy called THEN return StandardPricingStrategy")
    void shouldReturnStandardStrategy() {
        PricingStrategy strategy = factory.getStrategy(PricingStrategyType.STANDARD);
        assertThat(strategy).isSameAs(standardStrategy);
    }

    @Test
    @DisplayName("GIVEN EARLY_BIRD type WHEN getStrategy called THEN return EarlyBirdPricingStrategy")
    void shouldReturnEarlyBirdStrategy() {
        PricingStrategy strategy = factory.getStrategy(PricingStrategyType.EARLY_BIRD);
        assertThat(strategy).isSameAs(earlyBirdStrategy);
    }

    @Test
    @DisplayName("GIVEN DEMAND_SURGE type WHEN getStrategy called THEN return DemandSurgePricingStrategy")
    void shouldReturnDemandSurgeStrategy() {
        PricingStrategy strategy = factory.getStrategy(PricingStrategyType.DEMAND_SURGE);
        assertThat(strategy).isSameAs(demandSurgeStrategy);
    }

    @Test
    @DisplayName("GIVEN null type WHEN getStrategy called THEN throw DATA_INTEGRITY_VIOLATION (Fail-Secure)")
    void shouldThrowExceptionWhenTypeIsNull() {
        assertThatThrownBy(() -> factory.getStrategy(null))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.DATA_INTEGRITY_VIOLATION);
    }

    @Test
    @DisplayName("GIVEN unregistered strategy type WHEN getStrategy called THEN throw PRICING_STRATEGY_NOT_FOUND")
    void shouldThrowExceptionWhenStrategyNotRegistered() {
        PricingStrategyFactory partialFactory = new PricingStrategyFactory(List.of(standardStrategy));

        assertThatThrownBy(() -> partialFactory.getStrategy(PricingStrategyType.DEMAND_SURGE))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.PRICING_STRATEGY_NOT_FOUND);
    }

    @Test
    @DisplayName("getStrategies: Returns unmodifiable map of all registered strategies")
    void shouldReturnAllStrategiesInMap() {
        assertThat(factory.getStrategies()).hasSize(3);
        assertThat(factory.getStrategies().keySet()).containsExactlyInAnyOrder(
                PricingStrategyType.STANDARD,
                PricingStrategyType.EARLY_BIRD,
                PricingStrategyType.DEMAND_SURGE
        );
    }
}

