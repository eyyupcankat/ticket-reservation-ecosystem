package com.eyyupcankat.ticketreservation.common.ratelimit;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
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
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * {@link RateLimitFilter} için birim (unit) test paketi.
 *
 * <p>Kapsanan senaryolar:
 * <ul>
 *   <li>{@code shouldNotFilter}: OPTIONS pre-flight ve Swagger/OpenAPI yollarının muaf tutulması.</li>
 *   <li>Kademeli (Tier) eşleştirme ve izinli isteklerde filtre zincirinin devam etmesi.</li>
 *   <li>Kimliği doğrulanmış kullanıcı ({@code Authentication.getName()}) ile anonim istemci
 *       ({@code request.getRemoteAddr()}) ayrımı; {@code X-Forwarded-For} başlığının yok sayılması.</li>
 *   <li>Kota aşımında {@code X-Rate-Limit-Retry-After-Seconds} başlığının eklenmesi ve
 *       {@link HandlerExceptionResolver} üzerinden 429 {@link BaseException} delegasyonu.</li>
 *   <li>Redis kesintisinde ({@link RedisException}) Fail-Closed politikasıyla filtre zincirinin
 *       durdurulup istisnanın {@link HandlerExceptionResolver}'a (HTTP 503) delege edilmesi.</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("RateLimitFilter Unit Tests")
class RateLimitFilterTest {

    @Mock
    private RateLimitService rateLimitService;

    @Mock
    private HandlerExceptionResolver handlerExceptionResolver;

    @Mock
    private FilterChain filterChain;

    private RateLimitFilter rateLimitFilter;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        rateLimitFilter = new RateLimitFilter(rateLimitService, handlerExceptionResolver);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("shouldNotFilter should skip OPTIONS preflight and Swagger/OpenAPI endpoints")
    void shouldSkipOptionsAndSwaggerEndpoints() {
        MockHttpServletRequest optionsReq = new MockHttpServletRequest("OPTIONS", "/api/v1/auth/login");
        MockHttpServletRequest swaggerUiReq = new MockHttpServletRequest("GET", "/swagger-ui/index.html");
        MockHttpServletRequest apiDocsReq = new MockHttpServletRequest("GET", "/v3/api-docs/swagger-config");
        MockHttpServletRequest swaggerHtmlReq = new MockHttpServletRequest("GET", "/swagger-ui.html");
        MockHttpServletRequest apiReq = new MockHttpServletRequest("GET", "/api/v1/events");

        assertThat(rateLimitFilter.shouldNotFilter(optionsReq)).isTrue();
        assertThat(rateLimitFilter.shouldNotFilter(swaggerUiReq)).isTrue();
        assertThat(rateLimitFilter.shouldNotFilter(apiDocsReq)).isTrue();
        assertThat(rateLimitFilter.shouldNotFilter(swaggerHtmlReq)).isTrue();
        assertThat(rateLimitFilter.shouldNotFilter(apiReq)).isFalse();
    }

    @Test
    @DisplayName("Should resolve TIER_3_CRITICAL for critical POST endpoints and use authenticated user's email")
    void shouldUseAuthenticatedPrincipalAndTier3ForCriticalEndpoint() throws ServletException, IOException {
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                "user@example.com",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );
        SecurityContextHolder.getContext().setAuthentication(auth);

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/tickets");
        request.setRemoteAddr("10.0.0.1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        given(rateLimitService.tryConsume(RateLimitTier.TIER_3_CRITICAL, "user@example.com"))
                .willReturn(RateLimitDecision.permit(RateLimitTier.TIER_3_CRITICAL));

        rateLimitFilter.doFilter(request, response, filterChain);

        verify(rateLimitService).tryConsume(RateLimitTier.TIER_3_CRITICAL, "user@example.com");
        verify(filterChain).doFilter(request, response);
        verifyNoInteractions(handlerExceptionResolver);
    }

    @Test
    @DisplayName("Should use request.getRemoteAddr() for unauthenticated requests and ignore X-Forwarded-For")
    void shouldUseRemoteAddrAndIgnoreXForwardedForWhenUnauthenticated() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/events");
        request.setRemoteAddr("192.168.1.55");
        request.addHeader("X-Forwarded-For", "203.0.113.99");
        MockHttpServletResponse response = new MockHttpServletResponse();

        given(rateLimitService.tryConsume(RateLimitTier.TIER_1_GENERAL, "192.168.1.55"))
                .willReturn(RateLimitDecision.permit(RateLimitTier.TIER_1_GENERAL));

        rateLimitFilter.doFilter(request, response, filterChain);

        verify(rateLimitService).tryConsume(RateLimitTier.TIER_1_GENERAL, "192.168.1.55");
        verify(filterChain).doFilter(request, response);
    }

    @Test
    @DisplayName("Should fall back to request.getRemoteAddr() when Authentication is AnonymousAuthenticationToken")
    void shouldFallbackToRemoteAddrForAnonymousAuthentication() throws ServletException, IOException {
        AnonymousAuthenticationToken anonymousAuth = new AnonymousAuthenticationToken(
                "anonKey",
                "anonymousUser",
                List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))
        );
        SecurityContextHolder.getContext().setAuthentication(anonymousAuth);

        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/api/v1/events/42");
        request.setRemoteAddr("172.16.0.10");
        MockHttpServletResponse response = new MockHttpServletResponse();

        given(rateLimitService.tryConsume(RateLimitTier.TIER_2_MUTATION, "172.16.0.10"))
                .willReturn(RateLimitDecision.permit(RateLimitTier.TIER_2_MUTATION));

        rateLimitFilter.doFilter(request, response, filterChain);

        verify(rateLimitService).tryConsume(RateLimitTier.TIER_2_MUTATION, "172.16.0.10");
        verify(filterChain).doFilter(request, response);
    }

    @Test
    @DisplayName("Should set X-Rate-Limit-Retry-After-Seconds header and delegate 429 BaseException when quota exceeded")
    void shouldDelegateToHandlerExceptionResolverWithRetryAfterHeaderWhenDenied() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        request.setRemoteAddr("198.51.100.7");
        MockHttpServletResponse response = new MockHttpServletResponse();

        given(rateLimitService.tryConsume(RateLimitTier.TIER_3_CRITICAL, "198.51.100.7"))
                .willReturn(RateLimitDecision.deny(RateLimitTier.TIER_3_CRITICAL, 9L));

        rateLimitFilter.doFilter(request, response, filterChain);

        assertThat(response.getHeader(RateLimitFilter.RETRY_AFTER_HEADER)).isEqualTo("9");
        verify(filterChain, never()).doFilter(any(), any());

        ArgumentCaptor<Exception> exCaptor = ArgumentCaptor.forClass(Exception.class);
        verify(handlerExceptionResolver).resolveException(eq(request), eq(response), isNull(), exCaptor.capture());

        assertThat(exCaptor.getValue()).isInstanceOf(BaseException.class);
        BaseException baseEx = (BaseException) exCaptor.getValue();
        assertThat(baseEx.getMessageType()).isEqualTo(MessageType.TOO_MANY_REQUESTS);
        assertThat(baseEx.getMessage()).contains("9");
    }

    @Test
    @DisplayName("Should fail-closed and delegate RedisException to HandlerExceptionResolver when Redis is unavailable")
    void shouldDelegateRedisExceptionToHandlerExceptionResolverOnRedisOutage() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/tickets");
        request.setRemoteAddr("198.51.100.12");
        MockHttpServletResponse response = new MockHttpServletResponse();

        RedisException redisException = new RedisException("Redis connection refused");
        given(rateLimitService.tryConsume(RateLimitTier.TIER_3_CRITICAL, "198.51.100.12"))
                .willThrow(redisException);

        rateLimitFilter.doFilter(request, response, filterChain);

        verify(filterChain, never()).doFilter(any(), any());
        assertThat(response.getHeader(RateLimitFilter.RETRY_AFTER_HEADER)).isNull();

        ArgumentCaptor<Exception> exCaptor = ArgumentCaptor.forClass(Exception.class);
        verify(handlerExceptionResolver).resolveException(eq(request), eq(response), isNull(), exCaptor.capture());
        assertThat(exCaptor.getValue()).isSameAs(redisException);
    }
}
