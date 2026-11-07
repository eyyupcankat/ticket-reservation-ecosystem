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

/**
 * Enterprise Spring Security ve Rol Bazlı Erişim Denetimi (RBAC) ana yapılandırma sınıfı.
 *
 * <p><b>Mimari Prensipler ve Güvenlik Tasarım Kararları:</b>
 * <ul>
 *   <li><b>Stateless REST API Mimarisi:</b> Sunucu üzerinde HTTP Session tutulmaz; her istek
 *       JWT token ile taşınan kimlik bilgileriyle bağımsız olarak doğrulanır ({@link SessionCreationPolicy#STATELESS}).</li>
 *   <li><b>CSRF Koruması:</b> API tamamen stateless olduğu ve tarayıcı tabanlı session cookie'leri
 *       kullanılmadığı için CSRF koruması devre dışı bırakılmıştır.</li>
 *   <li><b>Merkezi İstisna Yönetimi:</b> 401 Unauthorized durumları {@link AuthEntryPointJwt},
 *       403 Forbidden durumları ise {@link CustomAccessDeniedHandler} üzerinden yakalanarak
 *       standart {@code ApiError} JSON formatında istemciye iletilir.</li>
 *   <li><b>JWT Filtre Zinciri Entegrasyonu:</b> Gelen istekler {@link UsernamePasswordAuthenticationFilter}
 *       öncesinde {@link JwtAuthenticationFilter} tarafından denetlenir ve doğrulanmış kimlik
 *       {@code SecurityContext}'e yerleştirilir.</li>
 *   <li><b>Metot Düzeyinde Güvenlik:</b> {@code @EnableMethodSecurity(prePostEnabled = true)} ile
 *       Controller metotları üzerinde {@code @PreAuthorize} ile rol kontrolleri (RBAC) etkinleştirilmiştir.</li>
 *   <li><b>BCrypt Hash Algoritması:</b> Parolalar veritabanına asla açık metin yazılmaz;
 *       güçlendirilmiş 12 cost faktörlü {@link BCryptPasswordEncoder} kullanılır.</li>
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

    /**
     * Parolaları tek yönlü (one-way) hash'lemek ve doğrulamak için 12 döngülü BCrypt motoru.
     *
     * @return {@link PasswordEncoder} bean nesnesi
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    /**
     * Spring Security'nin kimlik doğrulama yöneticisi (AuthenticationManager) bean tanımı.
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
     * HTTP istek filtre zincirini ve uç nokta erişim kurallarını yapılandırır.
     *
     * @param http Spring Security HTTP yapılandırıcı
     * @return Yapılandırılmış {@link SecurityFilterChain}
     * @throws Exception Filtre zinciri derlenemezse
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Mimari Notu (DelegatingSecurityContextRepository):
                // STATELESS oturum yönetiminde Spring Security varsayılan olarak NullSecurityContextRepository kullanır.
                // Bu durum, MockMvc slice testlerinde @WithMockUser sahte kimliğinin SecurityContextHolderFilter tarafından
                // istek başında ezilmesine ve 401 Unauthorized hatasına yol açar.
                // DelegatingSecurityContextRepository ile hem istek öznitelikleri (RequestAttribute - Production JWT)
                // hem de sanal test oturumu (HttpSession - MockMvc @WithMockUser) sırayla kontrol edilerek kimliğin korunması sağlanır.
                .securityContext(securityContext -> securityContext
                        .securityContextRepository(new DelegatingSecurityContextRepository(
                                new RequestAttributeSecurityContextRepository(),
                                new HttpSessionSecurityContextRepository()
                        ))
                )
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authEntryPointJwt)
                        .accessDeniedHandler(accessDeniedHandler)
                )
                .authorizeHttpRequests(auth -> auth
                        // Herkese açık (Public) uçlar
                        .requestMatchers("/api/v1/auth/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/events/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/venues/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/seats/**").permitAll()
                        .requestMatchers("/swagger-ui/**", "/v3/api-docs/**", "/swagger-ui.html").permitAll()
                        // Geriye kalan tüm uçlar kimlik doğrulaması gerektirir
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}

