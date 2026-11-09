package com.eyyupcankat.ticketreservation.common.security;

import com.eyyupcankat.ticketreservation.common.config.JacksonConfig;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.eyyupcankat.ticketreservation.common.security.config.CorsProperties;
import com.eyyupcankat.ticketreservation.common.security.config.SecurityConfig;
import com.eyyupcankat.ticketreservation.common.security.handler.AuthEntryPointJwt;
import com.eyyupcankat.ticketreservation.common.security.handler.CustomAccessDeniedHandler;
import com.eyyupcankat.ticketreservation.common.security.jwt.JwtAuthenticationFilter;
import com.eyyupcankat.ticketreservation.common.security.jwt.JwtTokenProvider;
import com.eyyupcankat.ticketreservation.common.security.service.CustomUserDetailsService;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.event.controller.EventController;
import com.eyyupcankat.ticketreservation.event.service.EventService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CORS ve HTTP Web Güvenlik Başlıkları Kapsamlı Dilim Testleri (Slice Tests).
 *
 * <p>Spring Boot 4 ve Spring Security 7 standartları doğrultusunda:
 * <ul>
 *   <li>İzinli origin'lerden gelen CORS pre-flight ({@code OPTIONS}) isteklerinin başarıyla karşılanması,</li>
 *   <li>İzinsiz (untrusted) origin isteklerinin reddedilmesi ve CORS başlığı verilmemesi,</li>
 *   <li>İstemcinin erişmesi gereken özel yanıt başlıklarının ({@code Access-Control-Expose-Headers}) doğrulanması,</li>
 *   <li>Pre-flight önbellekleme süresi ({@code Access-Control-Max-Age = 3600}) ve credentials denetimi,</li>
 *   <li>HTTP güvenlik başlıklarının (nosniff, DENY, HSTS, CSP, Referrer-Policy, Permissions-Policy) varlığı,</li>
 *   <li>HSTS'nin yalnızca HTTPS simülasyonunda basılması, düz HTTP'de basılmaması kuralı,</li>
 *   <li>Swagger ve OpenAPI uç noktalarının güvenlik başlıkları altında erişilebilirliği test edilir.</li>
 * </ul>
 */
@WebMvcTest(controllers = EventController.class)
@Import({
        SecurityConfig.class,
        CorsProperties.class,
        AuthEntryPointJwt.class,
        CustomAccessDeniedHandler.class,
        JwtAuthenticationFilter.class,
        GlobalExceptionHandler.class,
        GlobalResponseHandler.class,
        JacksonConfig.class
})
@DisplayName("CORS and Web Security Headers Slice Tests")
class SecurityHeadersTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EventService eventService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    @MockitoBean
    private SecurityService securityService;

    @Test
    @DisplayName("OPTIONS pre-flight request from allowed origin (localhost:3000) should return 200 with all CORS headers")
    void shouldAllowCorsPreflightFromAllowedOrigin() throws Exception {
        mockMvc.perform(options("/api/v1/events")
                        .header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Authorization,Content-Type,Idempotency-Key"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
                .andExpect(header().string("Access-Control-Allow-Methods", containsString("POST")))
                .andExpect(header().string("Access-Control-Allow-Headers", containsString("Authorization")))
                .andExpect(header().string("Access-Control-Allow-Headers", containsString("Idempotency-Key")))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
                .andExpect(header().string("Access-Control-Max-Age", "3600"));
    }

    @Test
    @DisplayName("OPTIONS pre-flight request from secondary allowed origin (localhost:5173) should return 200 with Allow-Origin header")
    void shouldAllowCorsPreflightFromSecondaryAllowedOrigin() throws Exception {
        mockMvc.perform(options("/api/v1/events")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

    @Test
    @DisplayName("OPTIONS pre-flight request from untrusted origin should be rejected with 403 Forbidden without Allow-Origin")
    void shouldRejectCorsPreflightFromUntrustedOrigin() throws Exception {
        mockMvc.perform(options("/api/v1/events")
                        .header("Origin", "http://malicious-site.com")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    @DisplayName("Simple CORS GET request should include Access-Control-Expose-Headers (Content-Disposition, Idempotency-Key)")
    void shouldIncludeExposedHeadersOnSimpleCorsRequest() throws Exception {
        given(eventService.searchEvents(any(), any())).willReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get("/api/v1/events")
                        .header("Origin", "http://localhost:3000"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
                .andExpect(header().string("Access-Control-Expose-Headers", containsString("Content-Disposition")))
                .andExpect(header().string("Access-Control-Expose-Headers", containsString("Authorization")))
                .andExpect(header().string("Access-Control-Expose-Headers", containsString("Idempotency-Key")));
    }

    @Test
    @DisplayName("API responses should include standard security headers (nosniff, DENY, CSP, Referrer, Permissions)")
    void shouldIncludeSecurityHeadersOnResponses() throws Exception {
        given(eventService.searchEvents(any(), any())).willReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get("/api/v1/events"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().string("Permissions-Policy", "geolocation=(), camera=(), microphone=()"))
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'self'")))
                .andExpect(header().string("Content-Security-Policy", containsString("script-src 'self' 'unsafe-inline'")))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")));
    }

    @Test
    @DisplayName("HTTPS request should include Strict-Transport-Security (HSTS) header")
    void shouldIncludeHstsHeaderOnHttpsRequest() throws Exception {
        given(eventService.searchEvents(any(), any())).willReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get("/api/v1/events").secure(true))
                .andExpect(status().isOk())
                .andExpect(header().string("Strict-Transport-Security", "max-age=31536000 ; includeSubDomains"));
    }

    @Test
    @DisplayName("Plain HTTP request should NOT include Strict-Transport-Security (HSTS) header (RFC 6797)")
    void shouldNotIncludeHstsHeaderOnHttpPlainRequest() throws Exception {
        given(eventService.searchEvents(any(), any())).willReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get("/api/v1/events").secure(false))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Strict-Transport-Security"));
    }

    @Test
    @DisplayName("Swagger and OpenAPI endpoints should remain publicly accessible under security headers")
    void shouldAllowPublicAccessToSwaggerAndApiDocsWithSecurityHeaders() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotEqualTo(401))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotEqualTo(403))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }
}
