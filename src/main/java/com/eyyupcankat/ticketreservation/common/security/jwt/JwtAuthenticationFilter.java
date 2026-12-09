package com.eyyupcankat.ticketreservation.common.security.jwt;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.blacklist.TokenBlacklistService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpHeaders;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;

/**
 * HTTP isteklerini filtreleyerek Bearer JWT token doğrulaması yapan ve
 * kimliği {@link SecurityContextHolder} içine yerleştiren güvenlik filtresi.
 *
 * <p><b>Mimari Prensipler & İşleyiş:</b>
 * <ul>
 *   <li><b>OncePerRequestFilter:</b> İstek başına yalnızca bir kez çalışması Spring tarafından garanti edilir.</li>
 *   <li><b>RFC 6750 (Bearer Token):</b> {@code Authorization: Bearer <token>} başlığı ayrıştırılır.
 *       "Bearer" kelimesi 'taşıyıcı/hamil' anlamına gelir ve token'ı elinde bulunduranın yetkili olduğunu simgeler.
 *       Aralarındaki boşluk karakteri ({@code "Bearer "}), kimlik doğrulama şemasını (Scheme)
 *       gerçek token değerinden ayıran standart sınırlayıcıdır.</li>
 *   <li><b>Merkezi Hata Köprüsü (HandlerExceptionResolver):</b> Servlet Filter katmanı Spring DispatcherServlet'ten
 *       önce çalıştığı için standart {@code @RestControllerAdvice} doğrudan filtre istisnalarını yakalayamaz.
 *       Bu nedenle filtrede yakalanan {@link BaseException} hataları {@link HandlerExceptionResolver} aracılığıyla
 *       doğrudan {@code GlobalExceptionHandler}'a yönlendirilir; böylece istemciye her zaman standart
 *       {@code ApiError} JSON yanıtı döner.</li>
 * </ul>
 */
@Slf4j
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    /**
     * RFC 6750 standardına göre Bearer kimlik doğrulama şeması ön eki.
     */
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenProvider jwtTokenProvider;
    private final UserDetailsService userDetailsService;
    private final HandlerExceptionResolver handlerExceptionResolver;
    // SecurityConfig'deki RateLimitFilter desenine paralel olarak ObjectProvider kullanılır;
    // böylece Redis/Blacklist bean'lerini yüklemeyen @WebMvcTest slice testleri (örn. SecurityRbacTest)
    // bağımlılık hatası vermeden çalışabilir.
    private final ObjectProvider<TokenBlacklistService> tokenBlacklistServiceProvider;

    public JwtAuthenticationFilter(
            JwtTokenProvider jwtTokenProvider,
            @Lazy UserDetailsService userDetailsService,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver handlerExceptionResolver,
            ObjectProvider<TokenBlacklistService> tokenBlacklistServiceProvider) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.userDetailsService = userDetailsService;
        this.handlerExceptionResolver = handlerExceptionResolver;
        this.tokenBlacklistServiceProvider = tokenBlacklistServiceProvider;
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {

        try {
            String jwt = extractJwtFromRequest(request);

            // Eğer istekte Bearer token varsa doğrula
            if (StringUtils.hasText(jwt)) {
                // Token geçersiz veya süresi dolmuşsa BaseException fırlatılır (Fail-Secure)
                jwtTokenProvider.validateTokenOrThrow(jwt);

                String email = jwtTokenProvider.getEmailFromToken(jwt);

                // Redis Token Blacklist & Global Revocation Denetimi (Zombie Token Koruması)
                TokenBlacklistService tokenBlacklistService = tokenBlacklistServiceProvider.getIfAvailable();
                if (tokenBlacklistService != null) {
                    String jti = jwtTokenProvider.getJtiFromToken(jwt);
                    long issuedAtEpochSecond = jwtTokenProvider.getIssuedAtEpochSecondFromToken(jwt);
                    if (tokenBlacklistService.isTokenRevoked(jti, email, issuedAtEpochSecond)) {
                        log.warn("Access rejected: JWT token [jti={}] for user [{}] has been revoked", jti, email);
                        throw new BaseException(MessageType.TOKEN_REVOKED);
                    }
                }

                // SecurityContext henüz bu thread için doldurulmamışsa kullanıcıyı yükle
                if (email != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                    UserDetails userDetails = userDetailsService.loadUserByUsername(email);
                    if (!userDetails.isAccountNonLocked() || !userDetails.isEnabled()) {
                        log.warn("Access rejected: Account is suspended for email [{}]", email);
                        throw new BaseException(MessageType.ACCOUNT_SUSPENDED);
                    }

                    UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                            userDetails,
                            null,
                            userDetails.getAuthorities());
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

                    SecurityContextHolder.getContext().setAuthentication(authentication);
                    log.debug("User [{}] successfully authenticated via JWT", email);
                }
            }

            // Hata yoksa filtre zincirini bir sonraki filtreye aktar
            filterChain.doFilter(request, response);

        } catch (Exception ex) {
            log.error("Authentication filter exception on [{}]: {}", request.getRequestURI(), ex.getMessage());
            // İstisnayı sessizce yutmak yerine GlobalExceptionHandler'a yönlendirerek standart ApiError dön
            handlerExceptionResolver.resolveException(request, response, null, ex);
        }
    }

    /**
     * HTTP Authorization başlığından "Bearer " ön ekini temizleyerek saf JWT metnini ayıklar.
     * Başlık yoksa veya "Bearer " ile başlamıyorsa {@code null} döner.
     */
    private String extractJwtFromRequest(HttpServletRequest request) {
        String bearerToken = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith(BEARER_PREFIX)) {
            return bearerToken.substring(BEARER_PREFIX.length()).trim();
        }
        return null;
    }
}
