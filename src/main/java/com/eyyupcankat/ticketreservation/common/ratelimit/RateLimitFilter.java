package com.eyyupcankat.ticketreservation.common.ratelimit;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.redisson.client.RedisException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;
import java.util.List;

/**
 * Gelen HTTP isteklerini kademeli hız sınırlandırma (Tiered Rate Limiting) kurallarına göre
 * denetleyen güvenlik filtresi.
 *
 * <p><b>Mimari Prensipler & İşleyiş:</b>
 * <ul>
 *   <li><b>DIP (Dependency Inversion Principle):</b> Doğrudan {@code RedissonClient} altyapısına değil,
 *       yalnızca {@link RateLimitService} arayüzüne bağımlıdır. Böylece filtre katmanı Redis'ten izole edilir
 *       ve {@code @WebMvcTest} slice testlerinde kolayca soyutlanabilir.</li>
 *   <li><b>Filtre Zinciri Konumu:</b> {@code SecurityConfig} içinde {@code JwtAuthenticationFilter}'dan
 *       <b>sonra</b> konumlandırılır. Bu sayede kimliği doğrulanmış kullanıcılar için
 *       {@link SecurityContextHolder} içindeki {@code Authentication.getName()} (e-posta) okunabilir;
 *       anonim isteklerde ise IP spoofing'i önlemek adına {@code X-Forwarded-For} yerine doğrudan
 *       {@link HttpServletRequest#getRemoteAddr()} kullanılır.</li>
 *   <li><b>Double-Filter Execution Önlemi:</b> {@code @Component} olarak işaretlendiği için Spring Boot
 *       varsayılan olarak bu filtreyi Servlet Container'a da kaydeder. {@code SecurityConfig} içindeki
 *       {@code FilterRegistrationBean.setEnabled(false)} tanımı ile filtrenin yalnızca Spring Security
 *       zincirinde bir kez çalışması garanti altına alınır.</li>
 *   <li><b>Merkezi İstisna Delegasyonu & Fail-Closed Kesinti Politikası:</b> Filter katmanı
 *       {@code @RestControllerAdvice} ({@code GlobalExceptionHandler}) önünde çalıştığı için doğrudan
 *       exception fırlatmak yerine {@link HandlerExceptionResolver} aracılığıyla kota aşımında
 *       {@link MessageType#TOO_MANY_REQUESTS} (HTTP 429), Redis kesintisinde ({@link RedisException})
 *       ise Fail-Closed yaklaşımla {@link MessageType#SERVICE_UNAVAILABLE} (HTTP 503) yanıtını
 *       standart {@code ApiError} JSON formatında istemciye döner.</li>
 * </ul>
 */
@Slf4j
public class RateLimitFilter extends OncePerRequestFilter {

    /**
     * Kota aşımında istemciye kaç saniye beklemesi gerektiğini bildiren standart HTTP yanıt başlığı.
     */
    public static final String RETRY_AFTER_HEADER = "X-Rate-Limit-Retry-After-Seconds";

    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

    /**
     * Gereksiz kota tüketimini önlemek için rate limit dışı bırakılan yollar.
     */
    private static final List<String> EXCLUDED_PATHS = List.of(
            "/swagger-ui/**",
            "/v3/api-docs/**",
            "/swagger-ui.html"
    );

    private final RateLimitService rateLimitService;
    private final HandlerExceptionResolver handlerExceptionResolver;

    public RateLimitFilter(
            RateLimitService rateLimitService,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver handlerExceptionResolver) {
        this.rateLimitService = rateLimitService;
        this.handlerExceptionResolver = handlerExceptionResolver;
    }

    /**
     * CORS pre-flight ({@code OPTIONS}) ve Swagger/OpenAPI dokümantasyon isteklerini
     * hız sınırlandırma denetiminden muaf tutar.
     *
     * @param request Gelen HTTP isteği
     * @return Filtre atlanacaksa {@code true}, denetlenecekse {@code false}
     */
    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }
        String requestUri = request.getRequestURI();
        if (!StringUtils.hasText(requestUri)) {
            return false;
        }
        return EXCLUDED_PATHS.stream().anyMatch(pattern -> PATH_MATCHER.match(pattern, requestUri));
    }

    /**
     * İsteğin HTTP metodu ve URI'sine göre {@link RateLimitTier} kademesini belirler,
     * istemci kimliği üzerinden kota tüketimini dener; kota aşıldığında
     * {@value #RETRY_AFTER_HEADER} başlığını ekleyerek {@link HandlerExceptionResolver} ile
     * HTTP 429 yanıtı döner. Redis altyapısı erişilemez durumdaysa ({@link RedisException}),
     * Fail-Closed politikası gereği istek zincirini durdurur ve istisnayı
     * {@link HandlerExceptionResolver} üzerinden HTTP 503 yanıtına yönlendirir.
     *
     * @param request     Gelen HTTP isteği
     * @param response    HTTP yanıt nesnesi
     * @param filterChain Sonraki filtrelere geçiş zinciri
     * @throws ServletException Servlet hatası oluşursa
     * @throws IOException      G/Ç hatası oluşursa
     */
    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {

        String clientIdentifier = resolveClientIdentifier(request);
        RateLimitTier tier = RateLimitTier.resolve(request.getMethod(), request.getRequestURI());

        RateLimitDecision decision;
        try {
            decision = rateLimitService.tryConsume(tier, clientIdentifier);
        } catch (RedisException ex) {
            // Fail-Closed (Güvenli Kapanma) Politikası: Hız sınırlandırma katmanı bir güvenlik kalkanıdır.
            // Redis kesintisinde hatayı sessizce yutup isteğe izin vermek (Fail-Open), sistemin
            // brute-force ve DoS saldırılarına karşı tamamen korumasız kalmasına yol açar.
            // İstisna HandlerExceptionResolver üzerinden GlobalExceptionHandler'a (HTTP 503) delege edilir.
            log.error("Rate limit check failed due to Redis outage for client [{}] on [{} {}] (tier: {}): {}",
                    clientIdentifier, request.getMethod(), request.getRequestURI(), tier, ex.getMessage(), ex);
            handlerExceptionResolver.resolveException(request, response, null, ex);
            return;
        }

        if (!decision.allowed()) {
            log.warn("Rate limit exceeded for client [{}] on [{} {}] (tier: {}, retryAfter: {}s)",
                    clientIdentifier, request.getMethod(), request.getRequestURI(),
                    tier, decision.retryAfterSeconds());
            response.setHeader(RETRY_AFTER_HEADER, String.valueOf(decision.retryAfterSeconds()));
            handlerExceptionResolver.resolveException(
                    request,
                    response,
                    null,
                    new BaseException(MessageType.TOO_MANY_REQUESTS, decision.retryAfterSeconds()));
            return;
        }

        filterChain.doFilter(request, response);
    }

    /**
     * İstek sahibinin benzersiz kota anahtarını belirler.
     *
     * <p><b>Güvenlik Notu (IP Spoofing Koruması):</b> Kimliği doğrulanmış ve anonim olmayan
     * kullanıcılar için {@link Authentication#getName()} (e-posta) kullanılır. Anonim isteklerde
     * ise istemci tarafından sahtelenebilen {@code X-Forwarded-For} başlığına kesinlikle güvenilmez;
     * doğrudan soket düzeyindeki {@link HttpServletRequest#getRemoteAddr()} değeri esas alınır.
     *
     * @param request Gelen HTTP isteği
     * @return Kota kovası için istemci tanımlayıcısı
     */
    private String resolveClientIdentifier(HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)
                && StringUtils.hasText(authentication.getName())) {
            return authentication.getName();
        }
        return request.getRemoteAddr();
    }
}
