package com.eyyupcankat.ticketreservation.common.ratelimit;

/**
 * Dağıtık hız sınırlandırma (Rate Limiting) motoru için Dependency Inversion Principle (DIP) soyutlaması.
 *
 * <p><b>Mimari Amaç:</b>
 * Filter katmanı ({@code RateLimitFilter}) doğrudan {@code RedissonClient} altyapısına bağımlı olmaz;
 * yalnızca bu arayüz üzerinden kota tüketimi yapar. Bu sayede Redis altyapısı izole edilir ve
 * {@code @WebMvcTest} gibi slice testlerinde kolayca mock'lanabilir.
 */
public interface RateLimitService {

    /**
     * Belirtilen kademe ve istemci kimliği için 1 adet istek hakkı (token) tüketmeyi dener.
     *
     * @param tier             Uygulanacak hız sınırlandırma kademesi (null olamaz).
     * @param clientIdentifier İstemciyi tanımlayan benzersiz anahtar (kimliği doğrulanmış kullanıcı e-postası
     *                         veya anonim istekler için {@code remoteAddr}; null/blank olamaz).
     * @return Kota durumunu ve reddedilme halinde bekleme süresini içeren {@link RateLimitDecision}.
     */
    RateLimitDecision tryConsume(RateLimitTier tier, String clientIdentifier);
}
