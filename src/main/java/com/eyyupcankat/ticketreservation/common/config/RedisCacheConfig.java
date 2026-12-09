package com.eyyupcankat.ticketreservation.common.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
import org.redisson.codec.JsonJacksonCodec;
import org.redisson.spring.cache.CacheConfig;
import org.redisson.spring.cache.RedissonSpringCacheManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Redis tabanlı dağıtık önbellek (Distributed Cache) ve dayanıklılık (Fail-Open / Degraded Mode) yapılandırması.
 *
 * <p><b>Mimarideki Rolü ve Tasarım Kararları:</b>
 * <ul>
 *   <li><b>Sınıf İsimlendirmesi ({@code RedisCacheConfig}):</b> Redisson'un kendi {@code org.redisson.spring.cache.CacheConfig}
 *       sınıfı ile isim çakışmasını önlemek ve okunabilirliği artırmak için {@code RedisCacheConfig} olarak adlandırılmıştır.</li>
 *   <li><b>ObjectMapper İzolasyonu ({@code objectMapper.copy()}):</b> {@link JsonJacksonCodec}, Redis'e yazılan
 *       polimorfik/DTO nesnelerini geri okuyabilmek için içindeki {@link ObjectMapper} üzerinde {@code defaultTyping}
 *       ayarlarını değiştirebilir. Doğrudan Spring'in global HTTP {@link ObjectMapper} bean'i verilseydi, tüm REST
 *       API yanıtlarına istenmeyen {@code @class} tip alanları sızardı. Kopya ({@code copy()}) kullanılarak HTTP
 *       serileştirmesi tamamen izole edilir.</li>
 *   <li><b>Sabit TTL (Fixed TTL, {@code maxIdleTime = 0}):</b> Etkinlik ({@code events}) ve mekan ({@code venues})
 *       önbellekleri kayan zaman aşımı (sliding expiration) yerine sabit TTL ile yapılandırılır. Böylece sık okunan
 *       ancak değişebilen verilerin sonsuza kadar önbellekte kalması önlenir.</li>
 *   <li><b>Transaction-Aware Senkronizasyon:</b> {@code setTransactionAware(true)} ile {@code @CacheEvict} ve
 *       {@code @CachePut} işlemleri yalnızca aktif Spring veritabanı transaction'ı başarıyla {@code commit}
 *       edildikten sonra (after-commit) uygulanır; rollback durumunda önbellek kirlenmez.</li>
 *   <li><b>Fail-Open (Degraded Mode):</b> {@link CachingConfigurer#errorHandler()} aracılığıyla Redis kesintilerinde
 *       istisna fırlatmak yerine uyarı logu basılır ve istek şeffaf biçimde PostgreSQL'e düşer (HTTP 503 önlenir).</li>
 * </ul>
 */
@Slf4j
@Configuration
@EnableCaching
public class RedisCacheConfig implements CachingConfigurer {

    public static final String EVENTS_CACHE = "events";
    public static final String VENUES_CACHE = "venues";

    private final long eventsTtlMinutes;
    private final long venuesTtlMinutes;

    /**
     * Ortam değişkenlerinden veya {@code application.yaml}'dan önbellek TTL sürelerini alır.
     *
     * @param eventsTtlMinutes {@code events} önbelleği için dakika cinsinden sabit yaşam süresi (varsayılan: 5)
     * @param venuesTtlMinutes {@code venues} önbelleği için dakika cinsinden sabit yaşam süresi (varsayılan: 10)
     */
    public RedisCacheConfig(
            @Value("${app.cache.events-ttl-minutes:5}") long eventsTtlMinutes,
            @Value("${app.cache.venues-ttl-minutes:10}") long venuesTtlMinutes) {
        this.eventsTtlMinutes = eventsTtlMinutes;
        this.venuesTtlMinutes = venuesTtlMinutes;
    }

    /**
     * Redisson tabanlı {@link CacheManager} bean'ini oluşturur.
     *
     * <p><b>Akış:</b>
     * <ol>
     *   <li>Global {@link ObjectMapper} kopyalanarak {@link JsonJacksonCodec} için izole bir mapper hazırlanır.</li>
     *   <li>{@code events} ve {@code venues} önbellekleri için sabit TTL ({@code maxIdleTime = 0}) tanımlanır.</li>
     *   <li>{@link RedissonSpringCacheManager} oluşturulup {@code transactionAware = true} etkinleştirilir.</li>
     * </ol>
     *
     * @param redissonClient aktif Redis bağlantısını yöneten {@link RedissonClient} bean'i
     * @param objectMapper   uygulamanın {@code JavaTimeModule} kayıtlı birincil {@link ObjectMapper} bean'i
     * @return transaction-aware ve JSON codec'li {@link CacheManager} örneği
     */
    @Bean
    public CacheManager cacheManager(RedissonClient redissonClient, ObjectMapper objectMapper) {
        // Kritik: Redisson'un JsonJacksonCodec'i defaultTyping açarak global HTTP ObjectMapper'ı bozmasın diye kopya alınır.
        ObjectMapper cacheObjectMapper = objectMapper.copy();

        Map<String, CacheConfig> config = buildCacheConfigs();

        RedissonSpringCacheManager manager = new RedissonSpringCacheManager(
                redissonClient,
                config,
                new JsonJacksonCodec(cacheObjectMapper)
        );
        // DB transaction rollback olursa cache eviction/put işleminin Redis'e yansımasını engellemek için after-commit beklenir.
        manager.setTransactionAware(true);
        return manager;
    }

    /**
     * {@code events} ve {@code venues} önbellekleri için sabit TTL ({@code maxIdleTime = 0}) haritasını üretir.
     *
     * @return önbellek adı &rarr; {@link CacheConfig} eşleşme haritası
     */
    Map<String, CacheConfig> buildCacheConfigs() {
        Map<String, CacheConfig> config = new HashMap<>();
        // maxIdleTime = 0: Kayan zaman aşımı kapalı; kayıtlar oluşturulma anından itibaren sabit TTL sonunda düşer.
        config.put(EVENTS_CACHE, new CacheConfig(TimeUnit.MINUTES.toMillis(eventsTtlMinutes), 0));
        config.put(VENUES_CACHE, new CacheConfig(TimeUnit.MINUTES.toMillis(venuesTtlMinutes), 0));
        return config;
    }

    /**
     * Redis önbellek hatalarında sistemin çalışmaya devam etmesini sağlayan Fail-Open {@link CacheErrorHandler} bean'i.
     *
     * <p>Okuma, yazma, silme veya temizleme sırasında Redis bağlantı/zaman aşımı hatası oluşursa istisnayı
     * yukarı fırlatmaz; yalnızca {@code WARN} seviyesinde loglayarak Spring'in asıl veritabanı metodunu
     * (PostgreSQL) çalıştırmasına izin verir.
     *
     * @return Degraded Mode (Fail-Open) davranışlı {@link CacheErrorHandler} örneği
     */
    @Bean
    @Override
    public CacheErrorHandler errorHandler() {
        return new CacheErrorHandler() {
            @Override
            public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
                log.warn("Redis cache GET failed (Degraded Mode - falling back to DB). cache={}, key={}, error={}",
                        resolveCacheName(cache), key, exception.getMessage());
            }

            @Override
            public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
                log.warn("Redis cache PUT failed (Degraded Mode - continuing without caching). cache={}, key={}, error={}",
                        resolveCacheName(cache), key, exception.getMessage());
            }

            @Override
            public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
                log.warn("Redis cache EVICT failed (Degraded Mode - entry will expire via TTL). cache={}, key={}, error={}",
                        resolveCacheName(cache), key, exception.getMessage());
            }

            @Override
            public void handleCacheClearError(RuntimeException exception, Cache cache) {
                log.warn("Redis cache CLEAR failed (Degraded Mode - entries will expire via TTL). cache={}, error={}",
                        resolveCacheName(cache), exception.getMessage());
            }

            private String resolveCacheName(Cache cache) {
                return cache != null ? cache.getName() : "unknown";
            }
        };
    }
}
