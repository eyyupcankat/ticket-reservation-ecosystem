package com.eyyupcankat.ticketreservation.pricing.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.pricing.strategy.PricingContext;
import com.eyyupcankat.ticketreservation.pricing.strategy.PricingStrategy;
import com.eyyupcankat.ticketreservation.pricing.strategy.PricingStrategyFactory;
import com.eyyupcankat.ticketreservation.pricing.strategy.PricingStrategyType;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * {@link PricingService} arayüzünün kurumsal implementasyonu.
 *
 * <p><b>Mimarideki Rolü:</b>
 * Veritabanından koltuk ve etkinlik bilgilerini sorgulayarak salonun güncel doluluk
 * oranını dinamik olarak hesaplar ve strateji fabrikası üzerinden ilgili algoritmayı
 * tetikler (DIP & OCP).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PricingServiceImpl implements PricingService {

    // Strateji eşik değerleri: DemandSurgePricingStrategy (> %80 doluluk) ve EarlyBirdPricingStrategy (> 30 gün) ile birebir hizalıdır.
    private static final double DEMAND_SURGE_OCCUPANCY_THRESHOLD = 0.80;
    private static final long EARLY_BIRD_THRESHOLD_DAYS = 30L;

    private final PricingStrategyFactory pricingStrategyFactory;
    private final SeatRepository seatRepository;
    private final EventRepository eventRepository;

    @Override
    public BigDecimal calculatePrice(PricingContext context, PricingStrategyType strategyType) {
        if (context == null) {
            throw new BaseException(MessageType.INVALID_PRICING_CONTEXT, "Pricing context cannot be null");
        }
        context.validate();

        PricingStrategyType effectiveType = strategyType != null ? strategyType : PricingStrategyType.STANDARD;
        PricingStrategy strategy = pricingStrategyFactory.getStrategy(effectiveType);

        BigDecimal price = strategy.calculatePrice(context);
        log.info("Calculated dynamic price: [{}] with strategy: [{}]", price, effectiveType);
        return price;
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal calculateSeatPrice(UUID seatId, PricingStrategyType strategyType) {
        return calculateSeatPrice(seatId, strategyType, LocalDateTime.now());
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal calculateSeatPrice(UUID seatId, PricingStrategyType strategyType, LocalDateTime purchaseTime) {
        PricingContext context = buildPricingContext(seatId, purchaseTime);
        return calculatePrice(context, strategyType);
    }

    /**
     * Verilen koltuk için veritabanındaki güncel doluluk ve etkinlik tarihi bilgilerini okuyarak
     * en uygun fiyatlandırma stratejisini sunucu tarafında otomatik belirler ve nihai fiyatı hesaplar.
     *
     * <p><b>İş Akışı ve Hata Yönetimi:</b>
     * <ol>
     *   <li>{@code seatId} null ise fail-secure olarak {@link MessageType#DATA_INTEGRITY_VIOLATION} fırlatılır.</li>
     *   <li>Koltuk ve bağlı etkinlik veritabanından sorgulanır; bulunamazsa ilgili {@code NOT_FOUND} istisnası fırlatılır.</li>
     *   <li>Doluluk oranı {@code (SOLD + LOCKED) / TOTAL} formülü ile hesaplanarak {@link PricingContext} oluşturulur.</li>
     *   <li>Doluluk {@code > 0.80} ise {@link PricingStrategyType#DEMAND_SURGE}, değilse ve kalan gün
     *       {@code > 30} ise {@link PricingStrategyType#EARLY_BIRD}, aksi durumda {@link PricingStrategyType#STANDARD} seçilir.</li>
     *   <li>Seçilen strateji {@link PricingStrategyFactory} üzerinden çalıştırılarak nihai tutar döndürülür.</li>
     * </ol>
     *
     * @param seatId dinamik fiyatı hesaplanacak koltuğun UUID kimliği
     * @return sunucu tarafında hesaplanan nihai koltuk fiyatı (BigDecimal, scale 2)
     */
    @Override
    @Transactional(readOnly = true)
    public BigDecimal calculateDynamicSeatPrice(UUID seatId) {
        PricingContext context = buildPricingContext(seatId, LocalDateTime.now());
        PricingStrategyType selectedStrategy = resolveDynamicStrategyType(context);

        log.debug("Auto-selected pricing strategy [{}] for seatId=[{}], occupancy=[{}%], daysUntilEvent=[{}]",
                selectedStrategy, seatId, context.getNormalizedOccupancyRate() * 100, context.getDaysUntilEvent());

        return calculatePrice(context, selectedStrategy);
    }

    /**
     * Koltuk ve etkinlik veritabanı kayıtlarından fiyatlandırma bağlamını ({@link PricingContext}) üretir.
     *
     * @param seatId       fiyatı hesaplanacak koltuğun UUID kimliği
     * @param purchaseTime satın alma zaman damgası (null ise {@link LocalDateTime#now()} kullanılır)
     * @return doğrulanmaya hazır fiyatlandırma bağlamı
     */
    private PricingContext buildPricingContext(UUID seatId, LocalDateTime purchaseTime) {
        if (seatId == null) {
            throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION, "Seat ID cannot be null for price calculation");
        }

        Seat seat = seatRepository.findById(seatId)
                .orElseThrow(() -> new BaseException(MessageType.SEAT_NOT_FOUND, "id", seatId.toString()));

        Event event = eventRepository.findById(seat.getEventId())
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", seat.getEventId().toString()));

        // Dinamik Doluluk Oranı Hesabı: (SOLD + LOCKED) / TOTAL
        long totalSeats = seatRepository.countByEventId(event.getId());
        long soldSeats = seatRepository.countByEventIdAndStatus(event.getId(), SeatStatus.SOLD);
        long lockedSeats = seatRepository.countByEventIdAndStatus(event.getId(), SeatStatus.LOCKED);
        long occupiedSeats = soldSeats + lockedSeats;

        double occupancyRate = totalSeats > 0 ? (double) occupiedSeats / totalSeats : 0.0;

        PricingContext context = PricingContext.builder()
                .basePrice(seat.getPrice())
                .eventDate(event.getDate())
                .occupancyRate(occupancyRate)
                .purchaseTime(purchaseTime != null ? purchaseTime : LocalDateTime.now())
                .build();

        log.debug("Building pricing context for seatId=[{}], eventId=[{}]: basePrice=[{}], occupancy=[{}%], daysUntilEvent=[{}]",
                seatId, event.getId(), seat.getPrice(), occupancyRate * 100, context.getDaysUntilEvent());

        return context;
    }

    /**
     * Bağlam metriklerine göre uygulanacak dinamik fiyatlandırma stratejisini belirler.
     * Yüksek talep (DEMAND_SURGE) kuralı erken rezervasyon (EARLY_BIRD) kuralından önceliklidir;
     * böylece hızlı dolan etkinliklerde indirim uygulanması önlenir.
     *
     * @param context salon doluluk ve etkinlik tarihi bağlamı
     * @return seçilen fiyatlandırma stratejisi türü
     */
    private PricingStrategyType resolveDynamicStrategyType(PricingContext context) {
        if (context.getNormalizedOccupancyRate() > DEMAND_SURGE_OCCUPANCY_THRESHOLD) {
            return PricingStrategyType.DEMAND_SURGE;
        }
        if (context.getDaysUntilEvent() > EARLY_BIRD_THRESHOLD_DAYS) {
            return PricingStrategyType.EARLY_BIRD;
        }
        return PricingStrategyType.STANDARD;
    }
}

