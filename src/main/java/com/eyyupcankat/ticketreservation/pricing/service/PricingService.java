package com.eyyupcankat.ticketreservation.pricing.service;

import com.eyyupcankat.ticketreservation.pricing.strategy.PricingContext;
import com.eyyupcankat.ticketreservation.pricing.strategy.PricingStrategyType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Dinamik fiyatlandırma motoru servis arayüzü (Pricing Service).
 *
 * <p><b>Mimarideki Rolü:</b>
 * Bilet satın alma ve koltuk sorgulama esnasında, seçilen stratejiye (STANDARD, EARLY_BIRD, DEMAND_SURGE)
 * ve etkinlik salonunun anlık dinamiklerine göre nihai koltuk fiyatını hesaplar.
 */
public interface PricingService {

    /**
     * Verilen bağlam nesnesi ve strateji türüne göre dinamik fiyatı hesaplar.
     *
     * @param context      fiyatlandırma parametreleri bağlamı
     * @param strategyType uygulanacak fiyatlandırma stratejisi
     * @return hesaplanan bilet fiyatı (BigDecimal, scale 2)
     */
    BigDecimal calculatePrice(PricingContext context, PricingStrategyType strategyType);

    /**
     * Verilen koltuk ID'si ve strateji türüne göre mevcut veritabanı durumunu
     * (etkinlik tarihi, doluluk oranı vb.) sorgulayarak nihai fiyatı hesaplar.
     *
     * @param seatId       koltuk UUID
     * @param strategyType uygulanacak fiyatlandırma stratejisi
     * @return hesaplanan güncel koltuk fiyatı
     */
    BigDecimal calculateSeatPrice(UUID seatId, PricingStrategyType strategyType);

    /**
     * Belirli bir satın alma zamanı simülasyonu için koltuk fiyatını hesaplar.
     *
     * @param seatId       koltuk UUID
     * @param strategyType uygulanacak fiyatlandırma stratejisi
     * @param purchaseTime bilet satın alma anı zaman damgası
     * @return hesaplanan koltuk fiyatı
     */
    BigDecimal calculateSeatPrice(UUID seatId, PricingStrategyType strategyType, LocalDateTime purchaseTime);

    /**
     * İstemciden strateji veya fiyat bilgisi almaksızın, sunucu tarafında güncel piyasa koşullarına
     * göre uygun fiyatlandırma stratejisini otomatik seçerek koltuğun nihai dinamik fiyatını hesaplar.
     *
     * <p><b>Strateji Öncelik Sırası (Sunucu Tarafı Güvenli Seçim):</b>
     * <ol>
     *   <li>Salon doluluk oranı talep patlaması eşiğini ({@code > %80}) aşıyorsa {@link PricingStrategyType#DEMAND_SURGE}</li>
     *   <li>Aksi halde etkinliğe kalan gün sayısı erken rezervasyon eşiğini ({@code > 30 gün}) aşıyorsa {@link PricingStrategyType#EARLY_BIRD}</li>
     *   <li>Diğer tüm durumlarda {@link PricingStrategyType#STANDARD}</li>
     * </ol>
     *
     * @param seatId dinamik fiyatı hesaplanacak koltuğun UUID kimliği
     * @return sunucu tarafında seçilen strateji ile hesaplanmış nihai bilet fiyatı (BigDecimal, scale 2)
     */
    BigDecimal calculateDynamicSeatPrice(UUID seatId);
}

