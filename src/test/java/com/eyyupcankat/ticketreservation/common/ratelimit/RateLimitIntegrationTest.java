package com.eyyupcankat.ticketreservation.common.ratelimit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Gerçek Redis (Redisson {@code RRateLimiter}) üzerinde uçtan uca Kademeli Hız Sınırlandırma
 * ({@link RateLimitFilter} + {@link RedissonRateLimitServiceImpl}) entegrasyon testi.
 *
 * <p>Kapsanan senaryolar:
 * <ul>
 *   <li>{@code TIER_3_CRITICAL} ({@code POST /api/v1/auth/login}, 5 istek / 10 sn) kotasının
 *       ilk 5 istekte izin vermesi, 6. istekte HTTP 429 + {@code X-Rate-Limit-Retry-After-Seconds}
 *       başlığı ve standart {@code ApiError} (1012) dönmesi.</li>
 *   <li>Double-Filter Execution olmadığını doğrulamak için tam 5 isteğe izin verilip 6. istekte
 *       reddedilmesi (eğer filtre iki kez çalışsaydı 3. istekte 429 dönerdi).</li>
 *   <li>Pencere süresi (10 sn TTL) dolduktan sonra istemcinin tekrar istek atabilmesi.</li>
 *   <li>{@code OPTIONS} pre-flight isteğinin kota tüketmemesi ve engellenmemesi.</li>
 * </ul>
 */
@SpringBootTest
@DisplayName("Rate Limiting Real Redis Integration Tests")
class RateLimitIntegrationTest {

    private static final String TEST_CLIENT_IP = "192.0.2.250";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private RedissonClient redissonClient;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
        cleanRateLimitKeys();
    }

    @AfterEach
    void tearDown() {
        cleanRateLimitKeys();
    }

    private void cleanRateLimitKeys() {
        redissonClient.getKeys().deleteByPattern("bucket:ratelimit:*:" + TEST_CLIENT_IP);
    }

    @Test
    @DisplayName("Should return 429 with Retry-After header after exceeding TIER_3_CRITICAL quota and recover after window TTL")
    void shouldEnforceTier3QuotaAndRecoverAfterWindowExpires() throws Exception {
        // 1. İlk 5 istek kotayı aşmamalı (double-filter execution olsaydı 3. istekte 429 dönerdi)
        for (int i = 1; i <= 5; i++) {
            MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"nonexistent@example.com\",\"password\":\"wrong\"}")
                            .with(req -> {
                                req.setRemoteAddr(TEST_CLIENT_IP);
                                return req;
                            }))
                    .andReturn();

            assertThat(result.getResponse().getStatus())
                    .as("Request #%d should not be rate limited", i)
                    .isNotEqualTo(429);
        }

        // 2. 6. istekte HTTP 429 Too Many Requests + X-Rate-Limit-Retry-After-Seconds + ApiError (1012) dönmeli
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nonexistent@example.com\",\"password\":\"wrong\"}")
                        .with(req -> {
                            req.setRemoteAddr(TEST_CLIENT_IP);
                            return req;
                        }))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(RateLimitFilter.RETRY_AFTER_HEADER))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.errorCode").value("1012"));

        // 3. OPTIONS pre-flight isteği kota dolu olsa bile engellenmemeli
        mockMvc.perform(options("/api/v1/auth/login")
                        .header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "POST")
                        .with(req -> {
                            req.setRemoteAddr(TEST_CLIENT_IP);
                            return req;
                        }))
                .andExpect(status().isOk());

        // 4. TIER_3_CRITICAL pencere süresi (10 saniye) dolduktan sonra istemci tekrar istek atabilmeli
        Thread.sleep(10_200L);

        MvcResult recoveredResult = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nonexistent@example.com\",\"password\":\"wrong\"}")
                        .with(req -> {
                            req.setRemoteAddr(TEST_CLIENT_IP);
                            return req;
                        }))
                .andReturn();

        assertThat(recoveredResult.getResponse().getStatus())
                .as("Request after 10s window expiry should not be rate limited")
                .isNotEqualTo(429);
    }
}
