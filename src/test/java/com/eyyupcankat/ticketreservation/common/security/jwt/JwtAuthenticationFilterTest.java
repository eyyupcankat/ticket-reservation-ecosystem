package com.eyyupcankat.ticketreservation.common.security.jwt;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.blacklist.TokenBlacklistService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.client.RedisException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;
import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class JwtAuthenticationFilterTest {

    @Mock
    private JwtTokenProvider jwtTokenProvider;

    @Mock
    private UserDetailsService userDetailsService;

    @Mock
    private HandlerExceptionResolver handlerExceptionResolver;

    @Mock
    private ObjectProvider<TokenBlacklistService> tokenBlacklistServiceProvider;

    @Mock
    private FilterChain filterChain;

    private JwtAuthenticationFilter jwtAuthenticationFilter;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        jwtAuthenticationFilter = new JwtAuthenticationFilter(
                jwtTokenProvider,
                userDetailsService,
                handlerExceptionResolver,
                tokenBlacklistServiceProvider);
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Should authenticate user and set SecurityContext when valid Bearer token is provided")
    void shouldAuthenticateWhenValidBearerTokenProvided() throws ServletException, IOException {
        String token = "valid.jwt.token";
        String email = "organizer@ticket.com";
        UserDetails userDetails = new User(
                email,
                "hashedPass",
                Collections.singletonList(new SimpleGrantedAuthority("ROLE_ORGANIZER")));

        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);

        given(jwtTokenProvider.getEmailFromToken(token)).willReturn(email);
        given(userDetailsService.loadUserByUsername(email)).willReturn(userDetails);

        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo(email);
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting(Object::toString)
                .containsExactly("ROLE_ORGANIZER");

        verify(jwtTokenProvider).validateTokenOrThrow(token);
        verify(filterChain).doFilter(request, response);
        verifyNoInteractions(handlerExceptionResolver);
    }

    @Test
    @DisplayName("Should dispatch to HandlerExceptionResolver when token validation throws BaseException")
    void shouldDispatchToResolverWhenTokenValidationFails() throws ServletException, IOException {
        String token = "expired.jwt.token";
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);

        willThrow(new BaseException(MessageType.TOKEN_EXPIRED))
                .given(jwtTokenProvider).validateTokenOrThrow(token);

        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verifyNoInteractions(userDetailsService);
        verifyNoInteractions(filterChain);
        verify(handlerExceptionResolver).resolveException(eq(request), eq(response), isNull(), any(BaseException.class));
    }

    @Test
    @DisplayName("Should continue filter chain when Authorization header is missing")
    void shouldProceedWhenAuthorizationHeaderIsMissing() throws ServletException, IOException {
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verifyNoInteractions(jwtTokenProvider);
        verifyNoInteractions(userDetailsService);
        verifyNoInteractions(handlerExceptionResolver);
        verify(filterChain).doFilter(request, response);
    }

    @Test
    @DisplayName("Should continue filter chain when Authorization header does not start with Bearer")
    void shouldProceedWhenAuthorizationHeaderNotBearer() throws ServletException, IOException {
        request.addHeader(HttpHeaders.AUTHORIZATION, "Basic dXNlcjpwYXNz");

        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verifyNoInteractions(jwtTokenProvider);
        verifyNoInteractions(userDetailsService);
        verifyNoInteractions(handlerExceptionResolver);
        verify(filterChain).doFilter(request, response);
    }

    @Test
    @DisplayName("Should dispatch to HandlerExceptionResolver when UserDetailsService throws exception")
    void shouldDispatchToResolverWhenUserNotFound() throws ServletException, IOException {
        String token = "valid.jwt.token";
        String email = "unknown@ticket.com";
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);

        given(jwtTokenProvider.getEmailFromToken(token)).willReturn(email);
        given(userDetailsService.loadUserByUsername(email))
                .willThrow(new UsernameNotFoundException("User not found"));

        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(handlerExceptionResolver).resolveException(eq(request), eq(response), isNull(), any(UsernameNotFoundException.class));
    }

    @Test
    @DisplayName("Should fail-closed and delegate RedisException to HandlerExceptionResolver when TokenBlacklistService fails")
    void shouldDelegateRedisExceptionToResolverWhenBlacklistCheckFails() throws ServletException, IOException {
        String token = "valid.jwt.token";
        String email = "user@ticket.com";
        String jti = "jti-redis-outage-123";
        long issuedAtEpochSecond = 1_700_000_000L;
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);

        TokenBlacklistService tokenBlacklistService = mock(TokenBlacklistService.class);
        RedisException redisException = new RedisException("Redis connection timeout during blacklist lookup");

        given(jwtTokenProvider.getEmailFromToken(token)).willReturn(email);
        given(tokenBlacklistServiceProvider.getIfAvailable()).willReturn(tokenBlacklistService);
        given(jwtTokenProvider.getJtiFromToken(token)).willReturn(jti);
        given(jwtTokenProvider.getIssuedAtEpochSecondFromToken(token)).willReturn(issuedAtEpochSecond);
        given(tokenBlacklistService.isTokenRevoked(jti, email, issuedAtEpochSecond)).willThrow(redisException);

        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verifyNoInteractions(userDetailsService);
        verifyNoInteractions(filterChain);

        ArgumentCaptor<Exception> exCaptor = ArgumentCaptor.forClass(Exception.class);
        verify(handlerExceptionResolver).resolveException(eq(request), eq(response), isNull(), exCaptor.capture());
        assertThat(exCaptor.getValue()).isSameAs(redisException);
    }
}
