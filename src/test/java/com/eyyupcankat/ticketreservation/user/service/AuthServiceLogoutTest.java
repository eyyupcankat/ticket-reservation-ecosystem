package com.eyyupcankat.ticketreservation.user.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.blacklist.TokenBlacklistService;
import com.eyyupcankat.ticketreservation.common.security.jwt.JwtProperties;
import com.eyyupcankat.ticketreservation.common.security.jwt.JwtTokenProvider;
import com.eyyupcankat.ticketreservation.user.dto.LogoutRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.RefreshTokenRequestDto;
import com.eyyupcankat.ticketreservation.user.mapper.UserMapper;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Tek cihazdan çıkış ({@code /logout}), tüm cihazlardan çıkış ({@code /logout-all}) ve
 * iptal edilmiş Refresh Token reddetme akışları için TDD birim testleri.
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceLogoutTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private JwtTokenProvider jwtTokenProvider;

    @Mock
    private JwtProperties jwtProperties;

    @Mock
    private UserMapper userMapper;

    @Mock
    private TokenBlacklistService tokenBlacklistService;

    @InjectMocks
    private AuthServiceImpl authService;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("logout → Tek cihaz çıkışında hem Access hem Refresh jti kara listeye alınmalı, revoked_before yazılmamalı")
    void shouldBlacklistBothAccessAndRefreshJtiOnSingleDeviceLogout() {
        String accessToken = "valid.access.token";
        String refreshToken = "valid.refresh.token";
        String email = "user@example.com";
        LogoutRequestDto request = new LogoutRequestDto(refreshToken);

        doNothing().when(jwtTokenProvider).validateAccessTokenOrThrow(accessToken);
        given(jwtTokenProvider.getEmailFromToken(accessToken)).willReturn(email);
        doNothing().when(jwtTokenProvider).validateRefreshTokenOrThrow(refreshToken);
        given(jwtTokenProvider.getEmailFromToken(refreshToken)).willReturn(email);

        given(jwtTokenProvider.getJtiFromToken(accessToken)).willReturn("access-jti-1");
        given(jwtTokenProvider.getRemainingExpirationMs(accessToken)).willReturn(600_000L);
        given(jwtTokenProvider.getJtiFromToken(refreshToken)).willReturn("refresh-jti-1");
        given(jwtTokenProvider.getRemainingExpirationMs(refreshToken)).willReturn(86_000_000L);

        authService.logout("Bearer " + accessToken, request);

        verify(tokenBlacklistService).blacklistToken("access-jti-1", 600_000L);
        verify(tokenBlacklistService).blacklistToken("refresh-jti-1", 86_000_000L);
        verify(tokenBlacklistService, never()).revokeAllUserTokensBefore(eq(email), anyLong(), anyLong());
    }

    @Test
    @DisplayName("logout → Başka kullanıcıya ait Refresh Token ile IDOR çıkış denemesinde ACCESS_DENIED fırlatılmalı")
    void shouldRejectLogoutWhenRefreshTokenBelongsToAnotherUser() {
        String accessToken = "userA.access.token";
        String refreshToken = "userB.refresh.token";
        LogoutRequestDto request = new LogoutRequestDto(refreshToken);

        doNothing().when(jwtTokenProvider).validateAccessTokenOrThrow(accessToken);
        given(jwtTokenProvider.getEmailFromToken(accessToken)).willReturn("userA@example.com");
        doNothing().when(jwtTokenProvider).validateRefreshTokenOrThrow(refreshToken);
        given(jwtTokenProvider.getEmailFromToken(refreshToken)).willReturn("userB@example.com");

        assertThatThrownBy(() -> authService.logout("Bearer " + accessToken, request))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.ACCESS_DENIED);

        verifyNoInteractions(tokenBlacklistService);
    }

    @Test
    @DisplayName("logout → Authorization Bearer başlığı eksikse UNAUTHORIZED fırlatılmalı")
    void shouldThrowUnauthorizedWhenBearerHeaderIsMissingOnLogout() {
        LogoutRequestDto request = new LogoutRequestDto("some.refresh.token");

        assertThatThrownBy(() -> authService.logout(null, request))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.UNAUTHORIZED);

        verifyNoInteractions(tokenBlacklistService);
    }

    @Test
    @DisplayName("logoutAll → Mevcut Access Token jti ve epoch saniye revoked_before Redis'e yazılmalı")
    void shouldBlacklistAccessJtiAndWriteRevokedBeforeEpochSecondOnLogoutAll() {
        String accessToken = "valid.access.token";
        String email = "user@example.com";
        long beforeEpochSecond = Instant.now().getEpochSecond();

        doNothing().when(jwtTokenProvider).validateAccessTokenOrThrow(accessToken);
        given(jwtTokenProvider.getEmailFromToken(accessToken)).willReturn(email);
        given(jwtTokenProvider.getJtiFromToken(accessToken)).willReturn("access-jti-all");
        given(jwtTokenProvider.getRemainingExpirationMs(accessToken)).willReturn(500_000L);
        given(jwtProperties.getRefreshExpirationMs()).willReturn(86_400_000L);

        authService.logoutAll("Bearer " + accessToken);

        long afterEpochSecond = Instant.now().getEpochSecond();

        verify(tokenBlacklistService).blacklistToken("access-jti-all", 500_000L);
        ArgumentCaptor<Long> epochCaptor = ArgumentCaptor.forClass(Long.class);
        verify(tokenBlacklistService).revokeAllUserTokensBefore(eq(email), epochCaptor.capture(), eq(86_400_000L));
        assertThat(epochCaptor.getValue()).isBetween(beforeEpochSecond, afterEpochSecond);
    }

    @Test
    @DisplayName("refreshToken → Kara listeye alınmış Refresh Token ile /refresh çağrıldığında TOKEN_REVOKED (401) fırlatılmalı")
    void shouldRejectRevokedRefreshTokenWith401() {
        String revokedRefreshToken = "revoked.refresh.token";
        String email = "user@example.com";
        RefreshTokenRequestDto request = new RefreshTokenRequestDto(revokedRefreshToken);

        doNothing().when(jwtTokenProvider).validateRefreshTokenOrThrow(revokedRefreshToken);
        given(jwtTokenProvider.getEmailFromToken(revokedRefreshToken)).willReturn(email);
        given(jwtTokenProvider.getJtiFromToken(revokedRefreshToken)).willReturn("revoked-refresh-jti");
        given(jwtTokenProvider.getIssuedAtEpochSecondFromToken(revokedRefreshToken)).willReturn(1_700_000_000L);
        given(tokenBlacklistService.isTokenRevoked("revoked-refresh-jti", email, 1_700_000_000L)).willReturn(true);

        assertThatThrownBy(() -> authService.refreshToken(request))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.TOKEN_REVOKED);

        verifyNoInteractions(userRepository);
    }
}
