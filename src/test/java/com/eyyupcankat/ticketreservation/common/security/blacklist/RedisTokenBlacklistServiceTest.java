package com.eyyupcankat.ticketreservation.common.security.blacklist;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * {@link RedisTokenBlacklistServiceImpl} için izole Mockito birim testleri.
 */
@ExtendWith(MockitoExtension.class)
class RedisTokenBlacklistServiceTest {

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RBucket<String> bucket;

    @InjectMocks
    private RedisTokenBlacklistServiceImpl tokenBlacklistService;

    @Test
    @DisplayName("blacklistToken → Pozitif TTL ile blacklist:token:{jti} anahtarını Redis'e yazmalı")
    void shouldBlacklistTokenWithRemainingTtl() {
        String jti = "jti-123";
        long ttlMs = 120_000L;
        doReturn(bucket).when(redissonClient).getBucket("blacklist:token:" + jti);

        tokenBlacklistService.blacklistToken(jti, ttlMs);

        verify(bucket).set("revoked", Duration.ofMillis(ttlMs));
    }

    @Test
    @DisplayName("blacklistToken → TTL <= 0 ise (süresi zaten dolmuşsa) Redis'e yazma yapmamalı")
    void shouldSkipBlacklistWriteWhenTtlIsZeroOrNegative() {
        tokenBlacklistService.blacklistToken("jti-expired", 0L);
        tokenBlacklistService.blacklistToken("jti-expired-neg", -500L);

        verifyNoInteractions(redissonClient);
    }

    @Test
    @DisplayName("blacklistToken → Boş veya null jti için INVALID_TOKEN fırlatmalı (Fail-Secure)")
    void shouldThrowInvalidTokenWhenJtiIsBlank() {
        assertThatThrownBy(() -> tokenBlacklistService.blacklistToken("  ", 10_000L))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.INVALID_TOKEN);

        verifyNoInteractions(redissonClient);
    }

    @Test
    @DisplayName("revokeAllUserTokensBefore → E-postayı normalize edip epoch saniyeyi TTL ile Redis'e yazmalı")
    void shouldRevokeAllUserTokensBeforeEpochSecond() {
        String email = "  User@Example.COM ";
        long revokedBeforeEpochSecond = 1_700_000_500L;
        long ttlMs = 86_400_000L;
        doReturn(bucket).when(redissonClient).getBucket("blacklist:user:user@example.com:revoked_before");

        tokenBlacklistService.revokeAllUserTokensBefore(email, revokedBeforeEpochSecond, ttlMs);

        verify(bucket).set("1700000500", Duration.ofMillis(ttlMs));
    }

    @Test
    @DisplayName("isTokenRevokedForUser → iat < revokedBefore ise true, iat == revokedBefore (aynı saniye re-login) ise false dönmeli")
    void shouldUseStrictLessThanComparisonForSameSecondReloginSafety() {
        String email = "user@example.com";
        doReturn(bucket).when(redissonClient).getBucket("blacklist:user:user@example.com:revoked_before");
        given(bucket.get()).willReturn("1700000500");

        assertThat(tokenBlacklistService.isTokenRevokedForUser(email, 1_700_000_499L)).isTrue();
        assertThat(tokenBlacklistService.isTokenRevokedForUser(email, 1_700_000_500L)).isFalse();
        assertThat(tokenBlacklistService.isTokenRevokedForUser(email, 1_700_000_501L)).isFalse();
    }

    @Test
    @DisplayName("isTokenRevoked → Tekil jti kara listedeyse veya iat < revokedBefore ise true dönmeli")
    void shouldReturnTrueWhenEitherJtiBlacklistedOrUserRevoked() {
        String jti = "jti-abc";
        String email = "user@example.com";

        doReturn(bucket).when(redissonClient).getBucket("blacklist:token:" + jti);
        given(bucket.isExists()).willReturn(true);

        assertThat(tokenBlacklistService.isTokenRevoked(jti, email, 1_700_000_600L)).isTrue();
    }
}
