package com.eyyupcankat.ticketreservation.pricing.strategy;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Fiyatlandırma stratejilerini dinamik olarak toplayıp türe göre servis eden fabrika bileşeni (Strategy Factory).
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * <ul>
 *   <li><b>Open-Closed Principle (OCP):</b> Spring IoC konteynerindeki tüm {@link PricingStrategy}
 *       bean'lerini kurucu metot üzerinden bir koleksiyon (List) olarak toplar ve {@link PricingStrategyType}
 *       anahtarıyla haritalandırır. Yeni bir strateji eklendiğinde fabrika sınıfında tek bir satır kod
 *       değiştirmeye gerek kalmaz.</li>
 *   <li><b>Fail-Secure:</b> İstenen strateji türü {@code null} veya sistemde kayıtlı değilse sessizce
 *       varsayılana düşmek yerine anında açık bir {@link BaseException} fırlatır.</li>
 * </ul>
 */
@Slf4j
@Component
public class PricingStrategyFactory {

    private final Map<PricingStrategyType, PricingStrategy> strategyMap;

    /**
     * Spring IoC konteyneri tarafından tespit edilen tüm {@link PricingStrategy} bileşenlerini enjekte eder.
     *
     * @param strategies sistemde tanımlı fiyatlandırma stratejisi bean'leri
     */
    public PricingStrategyFactory(List<PricingStrategy> strategies) {
        Map<PricingStrategyType, PricingStrategy> map = new EnumMap<>(PricingStrategyType.class);
        if (strategies != null) {
            for (PricingStrategy strategy : strategies) {
                map.put(strategy.getStrategyType(), strategy);
                log.info("Registered PricingStrategy: [{}] -> [{}]", strategy.getStrategyType(), strategy.getClass().getSimpleName());
            }
        }
        this.strategyMap = Collections.unmodifiableMap(map);
    }

    /**
     * İstenen strateji türüne karşılık gelen somut strateji uygulamasını döner.
     *
     * @param type istenen strateji türü (STANDARD, EARLY_BIRD, DEMAND_SURGE)
     * @return ilgili {@link PricingStrategy} nesnesi
     * @throws BaseException tür {@code null} ise veya eşleşen bir strateji bulunamazsa fırlatılır
     */
    public PricingStrategy getStrategy(PricingStrategyType type) {
        if (type == null) {
            log.warn("Fail-Secure: Null pricing strategy type requested");
            throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION, "Pricing strategy type cannot be null");
        }

        return Optional.ofNullable(strategyMap.get(type))
                .orElseThrow(() -> {
                    log.error("Fail-Secure: Pricing strategy not found for type: [{}]", type);
                    return new BaseException(MessageType.PRICING_STRATEGY_NOT_FOUND, type.name());
                });
    }

    /**
     * Sistemde kayıtlı aktif strateji türlerini döner.
     *
     * @return kayıtlı strateji türleri haritası
     */
    public Map<PricingStrategyType, PricingStrategy> getStrategies() {
        return strategyMap;
    }
}

