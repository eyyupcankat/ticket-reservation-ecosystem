package com.eyyupcankat.ticketreservation.common.config;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.redisson.codec.JsonJacksonCodec;
import org.redisson.spring.cache.CacheConfig;
import org.redisson.spring.cache.RedissonSpringCacheManager;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.BDDMockito.given;

/**
 * {@link RedisCacheConfig} ve Fail-Open {@link CacheErrorHandler} için birim testleri.
 *
 * <p>Redis kesintilerinde sistemin HTTP 503 döndürmeden PostgreSQL'e düşmesini (Degraded Mode),
 * global HTTP {@link ObjectMapper}'ın mutasyona uğramamasını ve {@code events}/{@code venues}
 * önbelleklerinin sabit TTL + transaction-aware ayarlarını doğrular.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("RedisCacheConfig & CacheErrorHandler Unit Tests")
class CacheErrorHandlerTest {

    private static final long EVENTS_TTL_MINUTES = 5L;
    private static final long VENUES_TTL_MINUTES = 10L;

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private Cache cache;

    private RedisCacheConfig redisCacheConfig;
    private CacheErrorHandler errorHandler;

    @BeforeEach
    void setUp() {
        redisCacheConfig = new RedisCacheConfig(EVENTS_TTL_MINUTES, VENUES_TTL_MINUTES);
        errorHandler = redisCacheConfig.errorHandler();
    }

    @Test
    @DisplayName("handleCacheGetError should swallow RedisException and not rethrow (Fail-Open)")
    void handleCacheGetError_whenRedisException_shouldNotThrow() {
        given(cache.getName()).willReturn(RedisCacheConfig.EVENTS_CACHE);
        RedisException exception = new RedisException("Redis connection refused");
        UUID key = UUID.randomUUID();

        assertThatCode(() -> errorHandler.handleCacheGetError(exception, cache, key))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("handleCachePutError should swallow RedisException and not rethrow (Fail-Open)")
    void handleCachePutError_whenRedisException_shouldNotThrow() {
        given(cache.getName()).willReturn(RedisCacheConfig.EVENTS_CACHE);
        RedisException exception = new RedisException("Redis write timeout");
        UUID key = UUID.randomUUID();

        assertThatCode(() -> errorHandler.handleCachePutError(exception, cache, key, "cached-payload"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("handleCacheEvictError should swallow RedisException and not rethrow (Fail-Open)")
    void handleCacheEvictError_whenRedisException_shouldNotThrow() {
        given(cache.getName()).willReturn(RedisCacheConfig.VENUES_CACHE);
        RedisException exception = new RedisException("Redis cluster down");
        UUID key = UUID.randomUUID();

        assertThatCode(() -> errorHandler.handleCacheEvictError(exception, cache, key))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("handleCacheClearError should swallow RedisException even when Cache reference is null")
    void handleCacheClearError_whenRedisException_shouldNotThrow() {
        RedisException exception = new RedisException("Redis clear failed");

        assertThatCode(() -> errorHandler.handleCacheClearError(exception, null))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("cacheManager should configure fixed TTLs, maxIdleTime=0, transactionAware=true, and isolate HTTP ObjectMapper")
    void cacheManager_shouldIsolateObjectMapperAndConfigureFixedTtlAndTransactionAware() throws Exception {
        ObjectMapper httpObjectMapper = new ObjectMapper();
        httpObjectMapper.registerModule(new JavaTimeModule());
        httpObjectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        httpObjectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        httpObjectMapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);

        CacheManager cacheManager = redisCacheConfig.cacheManager(redissonClient, httpObjectMapper);

        assertThat(cacheManager).isInstanceOf(RedissonSpringCacheManager.class);
        RedissonSpringCacheManager redissonCacheManager = (RedissonSpringCacheManager) cacheManager;

        // 1. Transaction-aware aktif olmalı (after-commit senkronizasyonu)
        assertThat(ReflectionTestUtils.getField(redissonCacheManager, "transactionAware")).isEqualTo(true);

        // 2. Codec JsonJacksonCodec olmalı ve global HTTP ObjectMapper mutasyona uğramamış olmalı
        assertThat(ReflectionTestUtils.getField(redissonCacheManager, "codec")).isInstanceOf(JsonJacksonCodec.class);
        SampleDto dto = new SampleDto("Konser", LocalDateTime.of(2026, 12, 9, 20, 0));
        String httpJson = httpObjectMapper.writeValueAsString(dto);
        assertThat(httpJson).doesNotContain("@class");

        // 3. events ve venues sabit TTL (maxIdleTime == 0) ile yapılandırılmış olmalı
        assertThat(redissonCacheManager.getCacheNames())
                .containsExactlyInAnyOrder(RedisCacheConfig.EVENTS_CACHE, RedisCacheConfig.VENUES_CACHE);

        Map<String, CacheConfig> configs = redisCacheConfig.buildCacheConfigs();
        assertThat(configs).containsKeys(RedisCacheConfig.EVENTS_CACHE, RedisCacheConfig.VENUES_CACHE);

        CacheConfig eventsConfig = configs.get(RedisCacheConfig.EVENTS_CACHE);
        assertThat(eventsConfig.getTTL()).isEqualTo(TimeUnit.MINUTES.toMillis(EVENTS_TTL_MINUTES));
        assertThat(eventsConfig.getMaxIdleTime()).isZero();

        CacheConfig venuesConfig = configs.get(RedisCacheConfig.VENUES_CACHE);
        assertThat(venuesConfig.getTTL()).isEqualTo(TimeUnit.MINUTES.toMillis(VENUES_TTL_MINUTES));
        assertThat(venuesConfig.getMaxIdleTime()).isZero();
    }

    private record SampleDto(String name, LocalDateTime eventDate) {
    }
}
