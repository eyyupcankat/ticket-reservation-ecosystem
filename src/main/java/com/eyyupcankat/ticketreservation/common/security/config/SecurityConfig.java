package com.eyyupcankat.ticketreservation.common.security.config;

import com.eyyupcankat.ticketreservation.common.security.handler.AuthEntryPointJwt;
import com.eyyupcankat.ticketreservation.common.security.handler.CustomAccessDeniedHandler;
import com.eyyupcankat.ticketreservation.common.security.jwt.JwtAuthenticationFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Enterprise Spring Security, CORS ve Web Güvenlik Başlıkları ana yapılandırma
 * sınıfı.
 *
 * <p>
 * <b>Mimari Prensipler ve Güvenlik Tasarım Kararları:</b>
 * <ul>
 * <li><b>Stateless REST API Mimarisi:</b> Sunucu üzerinde HTTP Session
 * tutulmaz; her istek
 * JWT token ile taşınan kimlik bilgileriyle bağımsız olarak doğrulanır
 * ({@link SessionCreationPolicy#STATELESS}).</li>
 * <li><b>CSRF Koruması:</b> API tamamen stateless olduğu ve tarayıcı tabanlı
 * session cookie'leri
 * kullanılmadığı için CSRF koruması devre dışı bırakılmıştır.</li>
 * <li><b>CORS (Cross-Origin Resource Sharing):</b>
 * {@link CorsConfigurationSource} ile yapılandırılan
 * kurallar çerçevesinde frontend istemcilerine kontrollü erişim sağlanır.
 * {@code CorsFilter},
 * güvenlik zincirinde en başta çalışarak pre-flight ({@code OPTIONS})
 * isteklerinin kimlik doğrulama
 * hatası (401/403) almasını engeller.</li>
 * <li><b>HTTP Güvenlik Başlıkları (Security Headers):</b>
 * <ul>
 * <li>{@code X-Content-Type-Options: nosniff} ile MIME-type sniffing
 * saldırıları önlenir.</li>
 * <li>{@code X-Frame-Options: DENY} ve {@code frame-ancestors 'none'} ile
 * Clickjacking saldırıları engellenir.</li>
 * <li>{@code Strict-Transport-Security (HSTS)} ile HTTPS iletişimi zorunlu
 * tutulur.</li>
 * <li>{@code Referrer-Policy: strict-origin-when-cross-origin} ile hassas API
 * URL sızıntıları önlenir.</li>
 * <li>{@code Permissions-Policy} ile gereksiz tarayıcı donanım erişimleri
 * (kamera, mikrofon, konum) kısıtlanır.</li>
 * <li>{@code Content-Security-Policy (CSP)} ile XSS saldırılarına karşı koruma
 * sağlanırken
 * Swagger UI dokümantasyonunu bozmayacak kurumsal direktifler tanımlanır.</li>
 * </ul>
 * </li>
 * <li><b>Merkezi İstisna Yönetimi:</b> 401 Unauthorized durumları
 * {@link AuthEntryPointJwt},
 * 403 Forbidden durumları ise {@link CustomAccessDeniedHandler} üzerinden
 * yakalanarak
 * standart {@code ApiError} JSON formatında istemciye iletilir.</li>
 * <li><b>JWT Filtre Zinciri Entegrasyonu:</b> Gelen istekler
 * {@link UsernamePasswordAuthenticationFilter}
 * öncesinde {@link JwtAuthenticationFilter} tarafından denetlenir ve
 * doğrulanmış kimlik
 * {@code SecurityContext}'e yerleştirilir.</li>
 * <li><b>Metot Düzeyinde Güvenlik:</b>
 * {@code @EnableMethodSecurity(prePostEnabled = true)} ile
 * Controller metotları üzerinde {@code @PreAuthorize} ile rol kontrolleri
 * (RBAC) etkinleştirilmiştir.</li>
 * <li><b>BCrypt Hash Algoritması:</b> Parolalar veritabanına asla açık metin
 * yazılmaz;
 * güçlendirilmiş 12 cost faktörlü {@link BCryptPasswordEncoder}
 * kullanılır.</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
@RequiredArgsConstructor
public class SecurityConfig {

        private final JwtAuthenticationFilter jwtAuthenticationFilter;
        private final AuthEntryPointJwt authEntryPointJwt;
        private final CustomAccessDeniedHandler accessDeniedHandler;
        private final CorsProperties corsProperties;

        /**
         * Parolaları tek yönlü (one-way) hash'lemek ve doğrulamak için 12 döngülü
         * BCrypt motoru.
         *
         * @return {@link PasswordEncoder} bean nesnesi
         */
        @Bean
        public PasswordEncoder passwordEncoder() {
                return new BCryptPasswordEncoder(12);
        }

        /**
         * Spring Security'nin kimlik doğrulama yöneticisi (AuthenticationManager) bean
         * tanımı.
         * Kullanıcı adı/parola doğrulaması için servis katmanında kullanılır.
         *
         * @param authenticationConfiguration Spring Security yapılandırma nesnesi
         * @return Yapılandırılmış {@link AuthenticationManager}
         * @throws Exception Yönetici oluşturulamazsa
         */
        @Bean
        public AuthenticationManager authenticationManager(AuthenticationConfiguration authenticationConfiguration)
                        throws Exception {
                return authenticationConfiguration.getAuthenticationManager();
        }

        /**
         * Çapraz Kaynak Paylaşımı (CORS) kurallarını belirleyen bean tanımı.
         *
         * <p>
         * <b>Mimarideki Rolü:</b>
         * <ul>
         * <li>İzin verilen origin adreslerini {@link CorsProperties} üzerinden dinamik
         * olarak bağlar.</li>
         * <li>İzin verilen HTTP metotlarını ve başlıklarını belirler.</li>
         * <li>İstemcinin (frontend) okuyabileceği özel yanıt başlıklarını (özellikle
         * Aşama 6.5 PDF indirme için
         * {@code Content-Disposition} ve idempotency için {@code Idempotency-Key})
         * açar.</li>
         * <li>Pre-flight isteklerinin tarayıcı tarafında 1 saat (3600 sn) boyunca
         * önbelleğe alınmasını sağlar.</li>
         * </ul>
         *
         * @return Yapılandırılmış {@link CorsConfigurationSource}
         */
        @Bean
        public CorsConfigurationSource corsConfigurationSource() {
                CorsConfiguration configuration = new CorsConfiguration();
                configuration.setAllowedOrigins(corsProperties.getAllowedOrigins());
                configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
                configuration.setAllowedHeaders(List.of(
                                "Authorization",
                                "Content-Type",
                                "X-Requested-With",
                                "Accept",
                                "Origin",
                                "Idempotency-Key",
                                "X-Idempotency-Key"));
                configuration.setExposedHeaders(List.of(
                                "Content-Disposition",
                                "Authorization",
                                "Idempotency-Key",
                                "X-Idempotency-Key"));
                configuration.setAllowCredentials(true);
                configuration.setMaxAge(3600L);

                UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
                source.registerCorsConfiguration("/**", configuration);
                return source;
        }

        /**
         * HTTP istek filtre zincirini, CORS yapılandırmasını, güvenlik başlıklarını
         * ve uç nokta erişim kurallarını yapılandırır.
         *
         * @param http Spring Security HTTP yapılandırıcı
         * @return Yapılandırılmış {@link SecurityFilterChain}
         * @throws Exception Filtre zinciri derlenemezse
         */
        @Bean
        public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
                http
                                // 1. CORS Filtre Zinciri Entegrasyonu (Pre-flight OPTIONS isteklerini en başta
                                // karşılar)
                                .cors(cors -> cors.configurationSource(corsConfigurationSource()))

                                // 2. Stateless API için CSRF devre dışı
                                .csrf(AbstractHttpConfigurer::disable)

                                // 3. Web Güvenlik Başlıkları (Security Headers)
                                .headers(headers -> {
                                        headers.contentTypeOptions(contentType -> {
                                        }); // X-Content-Type-Options: nosniff
                                        headers.frameOptions(frame -> frame.deny()); // X-Frame-Options: DENY
                                                                                     // (Clickjacking)
                                        headers.httpStrictTransportSecurity(hsts -> hsts
                                                        .includeSubDomains(true)
                                                        .maxAgeInSeconds(31536000L) // HSTS (1 yıl)
                                        );
                                        headers.referrerPolicy(referrer -> referrer
                                                        .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN));
                                        headers.permissionsPolicyHeader(permissions -> permissions
                                                        .policy("geolocation=(), camera=(), microphone=()"));
                                        headers.contentSecurityPolicy(csp -> csp
                                                        .policyDirectives("default-src 'self'; " +
                                                                        "script-src 'self' 'unsafe-inline'; " +
                                                                        "style-src 'self' 'unsafe-inline'; " +
                                                                        "img-src 'self' data: https:; " +
                                                                        "font-src 'self' data:; " +
                                                                        "connect-src 'self'; " +
                                                                        "frame-ancestors 'none'"));
                                })

                                // 4. Stateless Oturum Yönetimi
                                .sessionManagement(session -> session
                                                .sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                                // Mimari Notu (DelegatingSecurityContextRepository):
                                // STATELESS oturum yönetiminde Spring Security varsayılan olarak
                                // NullSecurityContextRepository kullanır.
                                // Bu durum, MockMvc slice testlerinde @WithMockUser sahte kimliğinin
                                // SecurityContextHolderFilter tarafından
                                // istek başında ezilmesine ve 401 Unauthorized hatasına yol açar.
                                // DelegatingSecurityContextRepository ile hem istek öznitelikleri
                                // (RequestAttribute - Production JWT)
                                // hem de sanal test oturumu (HttpSession - MockMvc @WithMockUser) sırayla
                                // kontrol edilerek kimliğin korunması sağlanır.
                                .securityContext(securityContext -> securityContext
                                                .securityContextRepository(new DelegatingSecurityContextRepository(
                                                                new RequestAttributeSecurityContextRepository(),
                                                                new HttpSessionSecurityContextRepository())))

                                // 5. İstisna İşleyicileri
                                .exceptionHandling(ex -> ex
                                                .authenticationEntryPoint(authEntryPointJwt)
                                                .accessDeniedHandler(accessDeniedHandler))

                                // 6. Uç Nokta Yetkilendirme Kuralları
                                .authorizeHttpRequests(auth -> auth
                                                // CORS Pre-flight (OPTIONS) istekleri doğrudan geçebilmelidir
                                                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()

                                                // Herkese açık (Public) uçlar
                                                .requestMatchers("/api/v1/auth/**").permitAll()
                                                .requestMatchers(HttpMethod.POST, "/api/v1/auth/register").permitAll()
                                                .requestMatchers(HttpMethod.GET, "/api/v1/events/*/reports",
                                                                "/api/v1/events/*/reports/**")
                                                .authenticated()
                                                .requestMatchers(HttpMethod.GET, "/api/v1/events/**").permitAll()
                                                .requestMatchers(HttpMethod.GET, "/api/v1/venues/**").permitAll()
                                                .requestMatchers(HttpMethod.GET, "/api/v1/seats/**").permitAll()
                                                .requestMatchers("/swagger-ui/**", "/v3/api-docs/**",
                                                                "/swagger-ui.html")
                                                .permitAll()

                                                // Geriye kalan tüm uçlar kimlik doğrulaması gerektirir
                                                .anyRequest().authenticated())

                                // 7. JWT Filtresi
                                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

                return http.build();
        }
}
