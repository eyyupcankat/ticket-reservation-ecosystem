package com.eyyupcankat.ticketreservation.common.ratelimit;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RRateLimiter;
import org.redisson.api.RateType;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Locale;

/**
 * {@link RateLimitService} arayüzünün Redisson {@link RRateLimiter} (Token Bucket) tabanlı kurumsal implementasyonu.
 *
 * <p><b>Mimari Prensipler ve Bellek Güvenliği:</b>
 * <ul>
 *   <li><b>Merkezi Token Bucket ({@link RateType#OVERALL}):</b> Çoklu uygulama replikaları arasında ortak
 *       kota sayımı sağlamak için {@code OVERALL} modu kullanılır.</li>
 *   <li><b>Redis Bellek Sızıntısı Önlemi (TTL Yönetimi):</b> Redisson {@code RRateLimiter} anahtarlarına
 *       varsayılan olarak TTL atamadığı için her kota kontrolünde pencere süresinin 2 katı
 *       ({@code windowSeconds * 2}) kadar süre aşımı atanır.</li>
 *   <li><b>Fail-Secure Parametre Doğrulaması:</b> Geçersiz {@code tier} veya boş/null {@code clientIdentifier}
 *       değerlerinde sessizce izin verilmez; doğrudan istisna fırlatılır.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RedissonRateLimitServiceImpl implements RateLimitService {

    private static final String BUCKET_KEY_PREFIX = "bucket:ratelimit:";

    private final RedissonClient redissonClient;

    /**
     * Belirtilen kademe ve istemci için Redisson {@link RRateLimiter} üzerinden token tüketmeyi dener.
     *
     * <p><b>Akış:</b>
     * <ol>
     *   <li>Parametreler fail-secure olarak doğrulanır.</li>
     *   <li>{@code bucket:ratelimit:{tier}:{clientIdentifier}} anahtarı ile {@link RRateLimiter} alınır.</li>
     *   <li>{@link RRateLimiter#trySetRate} ile kademe kapasitesi ve pencere süresi tanımlanır.</li>
     *   <li>{@link RRateLimiter#tryAcquire()} ile atomik token tüketimi denenir.</li>
     *   <li>Redis bellek sızıntısını önlemek için {@link RRateLimiter#expire(Duration)} ile TTL yenilenir.</li>
     * </ol>
     *
     * @param tier             Hız sınırlandırma kademesi.
     * @param clientIdentifier İstemci kimliği (kullanıcı adı/e-posta veya IP adresi).
     * @return İstek izinli ise {@link RateLimitDecision#permit(RateLimitTier)}, kota aşıldı ise
     *         {@link RateLimitDecision#deny(RateLimitTier, long)}.
     * @throws IllegalArgumentException {@code tier} null ise veya {@code clientIdentifier} null/boş ise.
     */
    @Override
    public RateLimitDecision tryConsume(RateLimitTier tier, String clientIdentifier) {
        if (tier == null) {
            throw new IllegalArgumentException("RateLimitTier must not be null");
        }
        if (clientIdentifier == null || clientIdentifier.isBlank()) {
            throw new IllegalArgumentException("Client identifier must not be null or blank");
        }

        String normalizedClientId = clientIdentifier.trim();
        String bucketKey = BUCKET_KEY_PREFIX + tier.name().toLowerCase(Locale.ROOT) + ":" + normalizedClientId;

        RRateLimiter rateLimiter = redissonClient.getRateLimiter(bucketKey);
        rateLimiter.trySetRate(RateType.OVERALL, tier.getCapacity(), Duration.ofSeconds(tier.getWindowSeconds()));

        boolean allowed = rateLimiter.tryAcquire();

        // Redisson RRateLimiter anahtarlarına varsayılan olarak TTL atanmaz; aktif olmayan istemcilerin
        // Redis belleğini şişirmesini önlemek için pencere süresinin 2 katı TTL atanır.
        // tryAcquire() sonrasında çağrılarak Redisson'ın oluşturduğu alt anahtarların da TTL alması sağlanır.
        rateLimiter.expire(Duration.ofSeconds(tier.getWindowSeconds() * 2L));

        if (allowed) {
            return RateLimitDecision.permit(tier);
        }

        log.warn("Rate limit exceeded for tier=[{}], client=[{}]", tier, normalizedClientId);
        return RateLimitDecision.deny(tier, tier.getWindowSeconds());
    }
}
