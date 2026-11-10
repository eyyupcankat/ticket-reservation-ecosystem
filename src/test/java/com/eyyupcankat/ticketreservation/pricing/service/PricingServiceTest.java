package com.eyyupcankat.ticketreservation.pricing.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.pricing.strategy.DemandSurgePricingStrategy;
import com.eyyupcankat.ticketreservation.pricing.strategy.EarlyBirdPricingStrategy;
import com.eyyupcankat.ticketreservation.pricing.strategy.PricingContext;
import com.eyyupcankat.ticketreservation.pricing.strategy.PricingStrategyFactory;
import com.eyyupcankat.ticketreservation.pricing.strategy.PricingStrategyType;
import com.eyyupcankat.ticketreservation.pricing.strategy.StandardPricingStrategy;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
@DisplayName("PricingService Unit Tests")
class PricingServiceTest {

    @Mock
    private SeatRepository seatRepository;

    @Mock
    private EventRepository eventRepository;

    private PricingStrategyFactory pricingStrategyFactory;
    private PricingServiceImpl pricingService;

    private UUID seatId;
    private UUID eventId;
    private Seat seat;
    private Event event;

    @BeforeEach
    void setUp() {
        pricingStrategyFactory = new PricingStrategyFactory(List.of(
                new StandardPricingStrategy(),
                new EarlyBirdPricingStrategy(),
                new DemandSurgePricingStrategy()
        ));

        pricingService = new PricingServiceImpl(
                pricingStrategyFactory,
                seatRepository,
                eventRepository
        );

        seatId = UUID.randomUUID();
        eventId = UUID.randomUUID();

        seat = Seat.builder()
                .eventId(eventId)
                .seatCode("A-101")
                .price(BigDecimal.valueOf(100.00))
                .status(SeatStatus.AVAILABLE)
                .build();
        seat.setId(seatId);

        event = Event.builder()
                .name("Rock Festival")
                .date(LocalDateTime.now().plusDays(40))
                .build();
        event.setId(eventId);
    }

    @Test
    @DisplayName("calculatePrice: Applies specified strategy correctly")
    void shouldCalculatePriceWithSpecifiedStrategy() {
        PricingContext context = PricingContext.builder()
                .basePrice(BigDecimal.valueOf(100.00))
                .eventDate(LocalDateTime.now().plusDays(40))
                .build();

        BigDecimal price = pricingService.calculatePrice(context, PricingStrategyType.EARLY_BIRD);

        assertThat(price).isEqualByComparingTo(BigDecimal.valueOf(80.00));
    }

    @Test
    @DisplayName("calculatePrice: Defaults to STANDARD when strategyType is null")
    void shouldDefaultToStandardStrategyWhenTypeIsNull() {
        PricingContext context = PricingContext.builder()
                .basePrice(BigDecimal.valueOf(100.00))
                .build();

        BigDecimal price = pricingService.calculatePrice(context, null);

        assertThat(price).isEqualByComparingTo(BigDecimal.valueOf(100.00));
    }

    @Test
    @DisplayName("calculatePrice: Throws exception when context is null")
    void shouldThrowExceptionWhenContextIsNull() {
        assertThatThrownBy(() -> pricingService.calculatePrice(null, PricingStrategyType.STANDARD))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.INVALID_PRICING_CONTEXT);
    }

    @Test
    @DisplayName("calculateSeatPrice: Calculates dynamic surge price based on database occupancy")
    void shouldCalculateDynamicPriceWithDatabaseOccupancy() {
        // GIVEN: 100 total seats, 85 occupied (85% occupancy > 80%)
        given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(event));
        given(seatRepository.countByEventId(eventId)).willReturn(100L);
        given(seatRepository.countByEventIdAndStatus(eventId, SeatStatus.SOLD)).willReturn(80L);
        given(seatRepository.countByEventIdAndStatus(eventId, SeatStatus.LOCKED)).willReturn(5L);

        // WHEN: DemandSurge strategy requested
        BigDecimal price = pricingService.calculateSeatPrice(seatId, PricingStrategyType.DEMAND_SURGE);

        // THEN: 100.00 * 1.25 = 125.00
        assertThat(price).isEqualByComparingTo(BigDecimal.valueOf(125.00));
    }

    @Test
    @DisplayName("calculateSeatPrice: Calculates early bird price when event is > 30 days away")
    void shouldCalculateEarlyBirdPriceWhenEventIsFarAway() {
        LocalDateTime purchaseTime = LocalDateTime.of(2026, 1, 1, 10, 0);
        event.setDate(purchaseTime.plusDays(35));

        given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(event));
        given(seatRepository.countByEventId(eventId)).willReturn(100L);
        given(seatRepository.countByEventIdAndStatus(eventId, SeatStatus.SOLD)).willReturn(10L);
        given(seatRepository.countByEventIdAndStatus(eventId, SeatStatus.LOCKED)).willReturn(0L);

        BigDecimal price = pricingService.calculateSeatPrice(seatId, PricingStrategyType.EARLY_BIRD, purchaseTime);

        // 100.00 * 0.80 = 80.00
        assertThat(price).isEqualByComparingTo(BigDecimal.valueOf(80.00));
    }

    @Test
    @DisplayName("calculateSeatPrice: Throws SEAT_NOT_FOUND when seat does not exist")
    void shouldThrowExceptionWhenSeatNotFound() {
        given(seatRepository.findById(seatId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> pricingService.calculateSeatPrice(seatId, PricingStrategyType.STANDARD))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.SEAT_NOT_FOUND);
    }

    @Test
    @DisplayName("calculateSeatPrice: Throws EVENT_NOT_FOUND when event does not exist")
    void shouldThrowExceptionWhenEventNotFound() {
        given(seatRepository.findById(seatId)).willReturn(Optional.of(seat));
        given(eventRepository.findById(eventId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> pricingService.calculateSeatPrice(seatId, PricingStrategyType.STANDARD))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.EVENT_NOT_FOUND);
    }

    @Test
    @DisplayName("calculateSeatPrice: Throws DATA_INTEGRITY_VIOLATION when seatId is null")
    void shouldThrowExceptionWhenSeatIdIsNull() {
        assertThatThrownBy(() -> pricingService.calculateSeatPrice(null, PricingStrategyType.STANDARD))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.DATA_INTEGRITY_VIOLATION);
    }
}

