package com.eyyupcankat.ticketreservation.common.ratelimit;

import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RRateLimiter;
import org.redisson.api.RateType;
import org.redisson.api.RedissonClient;
import org.springframework.http.HttpStatus;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * {@link RateLimitTier} ve {@link RedissonRateLimitServiceImpl} için birim testleri.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("RateLimitService & RateLimitTier Unit Tests")
class RateLimitServiceTest {

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RRateLimiter rateLimiter;

    @InjectMocks
    private RedissonRateLimitServiceImpl rateLimitService;

    @Nested
    @DisplayName("RateLimitTier.resolve Kural Haritası Testleri")
    class TierResolutionTests {

        @ParameterizedTest
        @CsvSource({
                "POST, /api/v1/auth/login",
                "POST, /api/v1/auth/register",
                "POST, /api/v1/auth/refresh",
                "POST, /api/v1/tickets",
                "POST, /api/v1/tickets/550e8400-e29b-41d4-a716-446655440000/refund",
                "POST, /api/v1/seats/123e4567-e89b-12d3-a456-426614174000/lock",
                "POST, /api/v1/seats/123e4567-e89b-12d3-a456-426614174000/unlock",
                "post, /api/v1/auth/login/"
        })
        @DisplayName("Kritik auth, bilet ve koltuk kilit uçları TIER_3_CRITICAL döndürmeli")
        void resolve_WhenCriticalEndpoint_ShouldReturnTier3Critical(String method, String uri) {
            RateLimitTier tier = RateLimitTier.resolve(method, uri);

            assertThat(tier).isEqualTo(RateLimitTier.TIER_3_CRITICAL);
            assertThat(tier.getCapacity()).isEqualTo(5L);
            assertThat(tier.getWindowSeconds()).isEqualTo(10L);
        }

        @ParameterizedTest
        @CsvSource({
                "POST, /api/v1/events",
                "POST, /api/v1/venues",
                "PUT, /api/v1/events/123",
                "PATCH, /api/v1/users/profile",
                "DELETE, /api/v1/events/123",
                "POST, /api/v1/tickets/123/refund/extra"
        })
        @DisplayName("Diğer mutasyon istekleri (POST/PUT/PATCH/DELETE) TIER_2_MUTATION döndürmeli")
        void resolve_WhenNonCriticalMutation_ShouldReturnTier2Mutation(String method, String uri) {
            RateLimitTier tier = RateLimitTier.resolve(method, uri);

            assertThat(tier).isEqualTo(RateLimitTier.TIER_2_MUTATION);
            assertThat(tier.getCapacity()).isEqualTo(10L);
            assertThat(tier.getWindowSeconds()).isEqualTo(60L);
        }

        @ParameterizedTest
        @CsvSource({
                "GET, /api/v1/events",
                "GET, /api/v1/tickets",
                "GET, /api/v1/auth/login",
                "HEAD, /api/v1/events"
        })
        @DisplayName("GET ve güvenli istekler TIER_1_GENERAL döndürmeli")
        void resolve_WhenGetOrSafeMethod_ShouldReturnTier1General(String method, String uri) {
            RateLimitTier tier = RateLimitTier.resolve(method, uri);

            assertThat(tier).isEqualTo(RateLimitTier.TIER_1_GENERAL);
            assertThat(tier.getCapacity()).isEqualTo(120L);
            assertThat(tier.getWindowSeconds()).isEqualTo(60L);
        }

        @Test
        @DisplayName("Null veya boş HTTP metodu güvenli varsayılan olarak TIER_1_GENERAL döndürmeli")
        void resolve_WhenNullOrBlankMethod_ShouldFallbackToTier1General() {
            assertThat(RateLimitTier.resolve(null, "/api/v1/events")).isEqualTo(RateLimitTier.TIER_1_GENERAL);
            assertThat(RateLimitTier.resolve("   ", "/api/v1/events")).isEqualTo(RateLimitTier.TIER_1_GENERAL);
        }
    }

    @Nested
    @DisplayName("RedissonRateLimitServiceImpl.tryConsume Testleri")
    class TryConsumeTests {

        @Test
        @DisplayName("Kota dahilindeki istekte izin verilmeli ve 2x windowSeconds TTL atanmalı")
        void tryConsume_WhenAllowed_ShouldPermitAndExpireBucket() {
            String clientId = "user@example.com";
            String expectedKey = "bucket:ratelimit:tier_3_critical:user@example.com";

            given(redissonClient.getRateLimiter(expectedKey)).willReturn(rateLimiter);
            given(rateLimiter.tryAcquire()).willReturn(true);

            RateLimitDecision decision = rateLimitService.tryConsume(RateLimitTier.TIER_3_CRITICAL, clientId);

            assertThat(decision.allowed()).isTrue();
            assertThat(decision.retryAfterSeconds()).isZero();
            assertThat(decision.tier()).isEqualTo(RateLimitTier.TIER_3_CRITICAL);

            verify(rateLimiter).trySetRate(RateType.OVERALL, 5L, Duration.ofSeconds(10L));
            verify(rateLimiter).tryAcquire();
            verify(rateLimiter).expire(Duration.ofSeconds(20L));
        }

        @Test
        @DisplayName("Kota aşıldığında istek reddedilmeli, retryAfterSeconds dönülmeli ve TTL yenilenmeli")
        void tryConsume_WhenQuotaExceeded_ShouldDenyWithRetryAfterAndExpireBucket() {
            String clientId = "192.168.1.10";
            String expectedKey = "bucket:ratelimit:tier_2_mutation:192.168.1.10";

            given(redissonClient.getRateLimiter(expectedKey)).willReturn(rateLimiter);
            given(rateLimiter.tryAcquire()).willReturn(false);

            RateLimitDecision decision = rateLimitService.tryConsume(RateLimitTier.TIER_2_MUTATION, "  " + clientId + "  ");

            assertThat(decision.allowed()).isFalse();
            assertThat(decision.retryAfterSeconds()).isEqualTo(60L);
            assertThat(decision.tier()).isEqualTo(RateLimitTier.TIER_2_MUTATION);

            verify(rateLimiter).trySetRate(RateType.OVERALL, 10L, Duration.ofSeconds(60L));
            verify(rateLimiter).tryAcquire();
            verify(rateLimiter).expire(Duration.ofSeconds(120L));
        }

        @Test
        @DisplayName("Null tier verildiğinde fail-secure olarak IllegalArgumentException fırlatmalı")
        void tryConsume_WhenTierIsNull_ShouldThrowIllegalArgumentException() {
            assertThatThrownBy(() -> rateLimitService.tryConsume(null, "127.0.0.1"))
                    .isInstanceOf(IllegalArgumentException.class);

            verifyNoInteractions(redissonClient);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "\t", "\n"})
        @DisplayName("Null veya boş clientIdentifier verildiğinde fail-secure olarak IllegalArgumentException fırlatmalı")
        void tryConsume_WhenClientIdentifierInvalid_ShouldThrowIllegalArgumentException(String invalidClientId) {
            assertThatThrownBy(() -> rateLimitService.tryConsume(RateLimitTier.TIER_1_GENERAL, invalidClientId))
                    .isInstanceOf(IllegalArgumentException.class);

            verifyNoInteractions(redissonClient);
        }
    }

    @Test
    @DisplayName("MessageType.TOO_MANY_REQUESTS doğru kod ve HTTP 429 statüsüne sahip olmalı")
    void messageType_TooManyRequests_ShouldMatchExpectedMetadata() {
        assertThat(MessageType.TOO_MANY_REQUESTS.getCode()).isEqualTo("1012");
        assertThat(MessageType.TOO_MANY_REQUESTS.getHttpStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(String.format(MessageType.TOO_MANY_REQUESTS.getMessage(), 10L))
                .isEqualTo("Too many requests. Please try again in 10 seconds.");
    }
}
