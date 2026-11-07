# Aşama 3: Güvenlik, Denetim ve Rol Yönetimi (Spring Security 7 / Spring Boot 4, JWT, RBAC & JPA Auditing)

## 1. Amaç ve Kapsam
Bu aşamada:
1. Spring Boot 4 / Spring Security mimarisinde **Stateless JWT (JSON Web Token)** tabanlı kimlik doğrulama altyapısı kurulacaktır (`JwtTokenProvider`, `JwtAuthenticationFilter`, `AuthEntryPointJwt`, `CustomAccessDeniedHandler`).
2. Kullanıcı kayıt, giriş ve kimlik doğrulama akışları (`/api/v1/auth/register`, `/api/v1/auth/login`, `/api/v1/auth/me`) yazılacaktır. Parolalar BCrypt ile hash'lenecektir.
3. Rol Bazlı Erişim Denetimi (**RBAC - Role-Based Access Control**) `@EnableMethodSecurity` ile kurgulanacak; `USER`, `ORGANIZER` ve `ADMIN` rolleri için endpoint erişim kısıtlamaları uygulanacaktır.
4. Organizatör ve Etkinlik Doğrulama (**Verification Engine**) iş mantığı kurgulanacak; `is_verified` alanı alıcılar için **güven rozeti ve filtreleme parametresi** olarak konumlandırılacak, Admin onay uçları yazılacaktır.
5. Dinamik **JPA Auditing** (`AuditorAwareImpl`), `SecurityContextHolder` ile entegre edilecek; veritabanındaki `created_by` ve `last_modified_by` alanlarına oturum açan kullanıcının e-postası otomatik olarak yazılacaktır.
6. **CORS** ve kurumsal **Web Güvenlik Başlıkları** (CSP, HSTS, X-Content-Type-Options, Frame-Options) yapılandırılacaktır.
7. Katı TDD ve Definition of Done kurallarına bağlı kalınarak tüm güvenlik filtreleri, JWT üretimi/doğrulaması, yetki denetimleri (`@WithMockUser` ile 401/403) ve servis mantıkları test edilecektir.

---

## 2. Alt Görevler (Sub-tasks)

### Görev 3.1: Spring Security Bağımlılıkları ve JWT Altyapısı (JWT Foundation)
- [x] 1. `pom.xml` konfigürasyonu:
  - `org.springframework.boot:spring-boot-starter-security`
  - `org.springframework.security:spring-security-test`
  - `io.jsonwebtoken:jjwt-api:0.12.6`, `jjwt-impl:0.12.6`, `jjwt-jackson:0.12.6`
- [x] 2. `application.yaml` ve `application-test.yaml` içine JWT ayarlarının eklenmesi:
  - `jwt.secret-key` (HMAC-SHA256 için en az 256-bit Base64/Hex anahtar)
  - `jwt.expiration-ms` (900000 - 15 dakika Access Token)
  - `jwt.refresh-expiration-ms` (86400000 - 24 saat Refresh Token)
- [x] 3. `common.security.jwt.JwtProperties` sınıfı (`@ConfigurationProperties(prefix = "jwt")`).
- [x] 4. `common.security.jwt.JwtTokenProvider`:
  - `generateAccessToken(Authentication authentication)` / `generateAccessToken(String email, Role role)` (15 dk)
  - `generateRefreshToken(String email)` (7 gün, type = REFRESH)
  - `validateTokenOrThrow(String token)` (Fail-Secure istisna yönetimi)
  - `validateRefreshTokenOrThrow(String token)` (Tip ve imza denetimi)
  - `getEmailFromToken(String token)` ve `getRoleFromToken(String token)`
- [x] 5. `common.security.jwt.JwtAuthenticationFilter` (`OncePerRequestFilter`):
  - HTTP `Authorization: Bearer <token>` başlığının okunması.
  - Token geçerliyse `UserDetailsService` ile kullanıcının yüklenmesi ve `SecurityContextHolder.getContext().setAuthentication(...)` kaydı.
  - Filtre seviyesindeki istisnaların `HandlerExceptionResolver` ile `GlobalExceptionHandler`'a yönlendirilmesi.
- [x] 6. `common.security.handler.AuthEntryPointJwt` (`AuthenticationEntryPoint`):
  - 401 Unauthorized durumlarında `GlobalExceptionHandler` ile uyumlu standart `ApiError` formatında JSON yanıt dönülmesi.
- [x] 7. `common.security.handler.CustomAccessDeniedHandler` (`AccessDeniedHandler`):
  - 403 Forbidden durumlarında `GlobalExceptionHandler` ile uyumlu standart `ApiError` formatında JSON yanıt dönülmesi.
- [x] 8. **TDD / Güvenlik Birim Testleri:**
  - `JwtTokenProviderTest`: Access token üretimi, Refresh token üretimi, tip uyuşmazlığı kontrolü, süresi dolmuş token reddi, geçersiz imza ve claims testleri.
  - `JwtAuthenticationFilterTest`: Geçerli token ile SecurityContext doldurma, geçersiz token durumunda HandlerExceptionResolver ile hata yönetimi testleri.
  - `AuthEntryPointJwtTest` & `CustomAccessDeniedHandlerTest`: 401 ve 403 hata formatlarının `ApiError` standart doğrulaması.

---

### Görev 3.2: Kimlik Doğrulama Servisi ve Auth Controller (Authentication Flow & Refresh Token)
- [x] 1. Kimlik Doğrulama DTO'ları:
  - `AuthLoginRequestDto` (`@NotBlank @Email String email`, `@NotBlank String password`)
  - `AuthRegisterRequestDto` (`@NotBlank @Email String email`, `@NotBlank @Size(min = 6) String password`, `Role role`)
  - `RefreshTokenRequestDto` (`@NotBlank String refreshToken`)
  - `AuthResponseDto` (`String accessToken`, `String refreshToken`, `String tokenType = "Bearer"`, `Long expiresIn`, `UserResponseDto user`)
- [x] 2. `common.security.service.CustomUserDetailsService` (`UserDetailsService`):
  - `loadUserByUsername(String email)`: `UserRepository.findByEmailIgnoreCase` ile kullanıcıyı çekip `org.springframework.security.core.userdetails.UserDetails` nesnesine dönüştürme.
- [x] 3. `user.service.AuthService` arayüzü ve `AuthServiceImpl`:
  - `register(AuthRegisterRequestDto)`:
    - E-posta mükerrerlik kontrolü (`existsByEmailIgnoreCase` -> `MessageType.USER_ALREADY_EXISTS`).
    - Parolanın `PasswordEncoder.encode(rawPassword)` ile hash'lenmesi.
    - `Role.ORGANIZER` ise `isVerified = false`, `Role.USER` ise `isVerified = true` olarak kaydedilmesi.
    - Başarılı kayıt sonrası Access Token (15 dk) ve Refresh Token (7 gün) üretimi ve `AuthResponseDto` dönüşü.
  - `login(AuthLoginRequestDto)`:
    - `AuthenticationManager.authenticate(...)` ile kimlik denetimi (`BadCredentialsException` -> `MessageType.INVALID_CREDENTIALS`).
    - Access Token ve Refresh Token üretimi ve `AuthResponseDto` dönüşü.
  - `refreshToken(RefreshTokenRequestDto)`:
    - Refresh token geçerlilik denetimi (`validateRefreshTokenOrThrow`).
    - Kullanıcının veritabanından çekilmesi ve yeni bir Access Token üretilerek dönülmesi.
  - `getCurrentUser()`: O anki oturum açmış kullanıcı bilgilerinin döndürülmesi (`/api/v1/auth/me`).
- [x] 4. `user.controller.AuthController` (`/api/v1/auth`):
  - `POST /register`: Yeni kullanıcı/organizatör kaydı (`@Valid`).
  - `POST /login`: Giriş yapma, Access & Refresh token alma (`@Valid`).
  - `POST /refresh`: Refresh token ile yeni Access token alma (`@Valid`).
  - `GET /me`: Oturum açan kullanıcının kendi profilini getirmesi.
- [x] 5. **TDD / Birim ve Controller Testleri:**
  - `CustomUserDetailsServiceTest`: Başarılı kullanıcı yükleme ve bulunamama durumunda `UsernameNotFoundException` testi.
  - `AuthServiceTest`: Başarılı register/login/refresh, mükerrer e-posta hatası, geçersiz refresh token kontrolü birim testleri (Mockito).
  - `AuthControllerTest` (`@WebMvcTest`): `/register`, `/login`, `/refresh` ve `/me` uçlarının MockMvc durum kodları ve JSON zarflama testleri.

---

### Görev 3.3: Spring Security Konfigürasyonu, Rol ve Sahiplik Bazlı Erişim Denetimi (RBAC & Ownership) ve REST Normalizasyonu
- [ ] 1. `common.security.config.SecurityConfig`:
  - `@Configuration`, `@EnableWebSecurity`, `@EnableMethodSecurity(prePostEnabled = true)`.
  - `SecurityFilterChain` bean tanımı:
    - `csrf(AbstractHttpConfigurer::disable)` (Stateless REST API).
    - `sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))`.
    - `exceptionHandling(ex -> ex.authenticationEntryPoint(authEntryPointJwt).accessDeniedHandler(accessDeniedHandler))`.
    - `addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)`.
  - HTTP Erişim Kuralları:
    - **Public (İzin Verilen / permitAll):**
      - `/api/v1/auth/**` (register, login, refresh)
      - `GET /api/v1/events/**` (Arama, listeleme, detay)
      - `GET /api/v1/venues/**` (Mekan listeleme, mekan detay, krokiler)
      - `GET /api/v1/seats/**` (Koltuk listeleme, müsait koltuk sayısı, koltuk detay)
      - `/swagger-ui/**`, `/v3/api-docs/**`, `/swagger-ui.html`
    - **Korumalı (Yetki Gerektiren / authenticated):**
      - Diğer tüm endpoint'ler kimlik doğrulaması (`authenticated()`) gerektirir ve controller seviyesinde `@PreAuthorize` ile korunur.
- [ ] 2. `PasswordEncoder` Bean (`BCryptPasswordEncoder(12)`) ve `AuthenticationManager` Bean (`AuthenticationConfiguration.getAuthenticationManager()`).
- [ ] 3. `common.security.service.SecurityService` (SpEL Sahiplik ve Rol Servisi):
  - `getAuthenticatedUser()`: `SecurityContextHolder`'dan aktif kullanıcıyı çeker; oturum yoksa `BaseException(MessageType.UNAUTHORIZED)` fırlatır (Fail-Secure).
  - `isAccountOwner(UUID userId)`: Aktif kullanıcı verilen `userId`'nin sahibi veya ADMIN ise `true` döner.
  - `isVenueOwner(UUID venueId)`: Aktif kullanıcı verilen mekanın oluşturanı (`createdBy == email`) veya ADMIN ise `true` döner.
  - `isEventOrganizer(UUID eventId)`: Aktif kullanıcı verilen etkinliğin sahibi (`event.userId == currentUser.id`) veya ADMIN ise `true` döner.
  - `isTicketOwner(UUID ticketId)`: Aktif kullanıcı verilen biletin sahibi (`ticket.userId == currentUser.id`) veya ADMIN ise `true` döner.
- [ ] 4. Repository & Service Katmanı Destekleri:
  - `TicketRepository`: `Page<Ticket> findByUserIdAndEventId(UUID userId, UUID eventId, Pageable pageable)` sorgusu.
  - `SeatRepository`: `Page<Seat> findByEventIdAndStatus(UUID eventId, SeatStatus status, Pageable pageable)` sorgusu.
  - `VenueRepository`: `Page<Venue> findByNameContainingIgnoreCaseAndCityIgnoreCase(String name, String city, Pageable pageable)` sorgusu.
  - `TicketService` & `TicketServiceImpl`:
    - `getTickets(UUID userId, UUID eventId, Pageable pageable)`: `userId` verilmişse `isAccountOwner`, `eventId` verilmişse `isEventOrganizer` denetimi yapılır. Parametresiz çağrıda Admin tüm biletleri, diğer kullanıcılar yalnızca kendi biletlerini görür.
    - `getMyTickets(pageable)`: `getTickets(null, null, pageable)` metoduna delege eder.
  - `SeatService` & `SeatServiceImpl`:
    - `getSeats(UUID eventId, SeatStatus status, Pageable pageable)`: Etkinlik koltuklarını isteğe bağlı statü filtresiyle sayfalı getirir.
- [ ] 5. Katı REST Normalizasyonu ve Controller Seviyesinde Metot Yetkilendirmeleri (`@PreAuthorize`):
  - **Genel Kural:** `/by-...` ve `/my-...` URI anti-pattern'leri kaldırılacak; sorgu parametreleri (`?param=...`) kullanılacaktır.
  - **User Domain (`UserController` - `/api/v1/users`):**
    - `POST /api/v1/users` -> `@PreAuthorize("hasRole('ADMIN')")`
    - `GET /api/v1/users` -> `@PreAuthorize("hasRole('ADMIN')")` (`@RequestParam(required = false) String email`, `Pageable pageable`)
    - `GET /api/v1/users/{id}` -> `@PreAuthorize("hasRole('ADMIN') or @securityService.isAccountOwner(#id)")`
    - `DELETE /api/v1/users/{id}` -> `@PreAuthorize("hasRole('ADMIN') or @securityService.isAccountOwner(#id)")`
  - **Venue Domain (`VenueController` & `VenueSeatMapController`):**
    - `POST /api/v1/venues` -> `@PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")`
    - `GET /api/v1/venues` -> Halka açık (`?name=...&city=...&page=...`)
    - `GET /api/v1/venues/{id}` -> Halka açık
    - `DELETE /api/v1/venues/{id}` -> `@PreAuthorize("hasRole('ADMIN') or @securityService.isVenueOwner(#id)")`
    - `GET /api/v1/venues/{id}/seat-map` -> Halka açık
    - `PUT /api/v1/venues/{id}/seat-map` -> `@PreAuthorize("hasRole('ADMIN') or @securityService.isVenueOwner(#id)")`
    - `DELETE /api/v1/venues/{id}/seat-map` -> `@PreAuthorize("hasRole('ADMIN') or @securityService.isVenueOwner(#id)")`
  - **Event Domain (`EventController` - `/api/v1/events`):**
    - `POST /api/v1/events` -> `@PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")`
    - `GET /api/v1/events` -> Halka açık (`?name=...&status=...&page=...`)
    - `GET /api/v1/events/{id}` -> Halka açık
    - `PATCH /api/v1/events/{id}/status` -> `@PreAuthorize("hasRole('ADMIN') or @securityService.isEventOrganizer(#id)")`
    - `DELETE /api/v1/events/{id}` -> `@PreAuthorize("hasRole('ADMIN') or @securityService.isEventOrganizer(#id)")`
  - **Seat Domain (`SeatController` - `/api/v1/seats`):**
    - `POST /api/v1/seats/bulk` -> `@PreAuthorize("hasRole('ADMIN') or @securityService.isEventOrganizer(#requestDto.eventId)")`
    - `GET /api/v1/seats` -> Halka açık (`?eventId=...&status=...&page=...`)
    - `GET /api/v1/seats/{id}` -> Halka açık
    - `GET /api/v1/seats/available-count` -> Halka açık (`?eventId=...`)
  - **Ticket Domain (`TicketController` - `/api/v1/tickets`):**
    - `POST /api/v1/tickets` & `POST /api/v1/tickets/purchase` -> `@PreAuthorize("hasAnyRole('USER', 'ADMIN')")`
    - `GET /api/v1/tickets` -> `@PreAuthorize("isAuthenticated()")` (`?userId=...&eventId=...&page=...`)
    - `GET /api/v1/tickets/{id}` -> `@PreAuthorize("hasRole('ADMIN') or @securityService.isTicketOwner(#id)")`
    - `POST /api/v1/tickets/{id}/refund` -> `@PreAuthorize("hasRole('ADMIN') or @securityService.isTicketOwner(#id)")`
- [ ] 6. **Spring Boot 4 / Spring 7 Test Standartları:**
  - Mock bağımlılıklar için `@MockBean` yerine Spring 7 `@MockitoBean` (`org.springframework.test.context.bean.override.mockito.MockitoBean`) kullanılmalıdır.
  - `WebMvcTest` için `org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest` import edilmelidir.
- [ ] 7. **TDD / RBAC, Sahiplik ve REST Normalizasyon Testleri:**
  - `SecurityServiceTest`: 8 birim testi (tüm sahiplik metotları, Admin üstünlüğü ve fail-secure istisnaları).
  - Normalize edilen controller uçları için birim/slice testlerinin güncellenmesi (`UserControllerTest`, `VenueControllerTest`, `EventControllerTest`, `SeatControllerTest`, `TicketControllerTest`, `SeatServiceTest`, `TicketServiceTest`).
  - `SecurityRbacTest`: 401 Unauthorized, 403 Forbidden (rol yetersizliği ve sahiplik ihlalleri), 200/201 Yetkili başarı senaryoları ve Public uç testleri.

---

### Görev 3.4: Organizatör ve Etkinlik Doğrulama İş Akışları (Verification Engine)
- [ ] 1. İş Mantığı Kuralları:
  - `is_verified` alanı bir engelleme mekanizması değil, **güven rozeti ve arama filtresidir**.
  - Yeni kayıt olan organizatörler varsayılan olarak `is_verified = false` ile başlar; ancak etkinlik oluşturabilirler.
  - Etkinlik arama filtrelerinde (`GET /api/v1/events?isVerified=true`) son kullanıcılar yalnızca onaylı organizatörlerin etkinliklerini listeleyebilir.
  - Admin dilediği zaman organizatörü (`is_verified = true`) ve etkinliği (`is_verified = true`) onaylayabilir.
- [ ] 2. Admin Yönetim Endpoint'leri:
  - `PATCH /api/v1/users/{id}/verify`: Admin'in organizatörü onaylaması (`@PreAuthorize("hasRole('ADMIN')")`).
  - `PATCH /api/v1/events/{id}/verify`: Admin'in etkinliği onaylaması (`@PreAuthorize("hasRole('ADMIN')")`).
- [ ] 3. `MessageType` Güncellemeleri:
  - `ORGANIZER_NOT_VERIFIED(2004, "Organizer account is not verified by admin yet.")`
  - `ACCESS_DENIED(1005, "You do not have permission to access this resource.")`
  - `UNAUTHORIZED(1006, "Full authentication is required to access this resource.")`
  - `INVALID_CREDENTIALS(2005, "Invalid email or password.")`
- [ ] 4. **TDD / Verification Testleri:**
  - Onaysız organizatörün etkinlik oluşturma denemesi iş kuralı testi.
  - Admin'in organizatör ve etkinlik onaylama servis ve controller testleri.

---

### Görev 3.5: Dinamik JPA Auditing (`AuditorAware` & SecurityContext Entegrasyonu)
- [ ] 1. `common.auditing.AuditorAwareImpl` sınıfının güncellenmesi:
  - `SecurityContextHolder.getContext().getAuthentication()` nesnesinin kontrol edilmesi.
  - Eğer `authentication != null && authentication.isAuthenticated() && !(authentication instanceof AnonymousAuthenticationToken)` ise kullanıcının e-posta adresinin döndürülmesi (`authentication.getName()`).
  - Fallback / Unauthenticated senaryosu: Oturum yoksa (ör. DataInitializer, sistem görevleri) `"system"` döndürülmesi.
- [ ] 2. JPA Auditing Doğrulaması:
  - Bir entity kaydedildiğinde (`User`, `Event`, `Ticket`), `created_by` ve `last_modified_by` sütunlarına giriş yapan kullanıcının e-postasının otomatik yazılması.
- [ ] 3. **TDD / AuditorAwareImplTest:**
  - Mock SecurityContext altında oturum açmış kullanıcının e-posta adresinin dönmesi testi.
  - Anonymous kullanıcı durumunda `"system"` dönmesi testi.
  - Boş SecurityContext durumunda `"system"` dönmesi testi.

---

### Görev 3.6: CORS ve Web Güvenlik Başlıkları (CORS & Security Headers)
- [ ] 1. `CorsConfigurationSource` Bean Yapılandırması:
  - `allowedOrigins`: `http://localhost:3000`, `http://localhost:5173` (Next.js, Vite/React client'lar).
  - `allowedMethods`: `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `OPTIONS`.
  - `allowedHeaders`: `Authorization`, `Content-Type`, `X-Requested-With`, `Accept`, `Origin`, `Idempotency-Key`.
  - `allowCredentials`: `true`.
  - `maxAge`: `3600L` (Pre-flight cache).
- [ ] 2. HTTP Güvenlik Başlıkları (Security Headers):
  - `X-Content-Type-Options: nosniff` (MIME sniffing engelleme).
  - `X-Frame-Options: DENY` (Clickjacking saldırılarını engelleme).
  - `Strict-Transport-Security` (HSTS - Prodüksiyonda HTTPS zorunluluğu).
  - `Content-Security-Policy` (CSP).
- [ ] 3. **TDD / SecurityHeadersTest (`@WebMvcTest`):**
  - Controller yanıtlarındaki HTTP güvenlik başlıklarının ve CORS pre-flight (`OPTIONS`) yanıtlarının doğrulanması.

---

## 3. Kabul Kriterleri (Definition of Done)
1. `./mvnw clean test` komutu tüm yeni güvenlik testleri dahil **0 hata** ile geçmelidir.
2. Token içermeyen veya geçersiz token içeren korumalı isteklere standart `ApiError` formatında **401 Unauthorized** dönmelidir.
3. Rolü yetersiz kullanıcıların (örn: USER rolünün Admin endpoint'ine gitmesi) isteklerine standart `ApiError` formatında **403 Forbidden** dönmelidir.
4. Kayıt olan kullanıcıların şifreleri veritabanına asla düz metin (plain text) yazılmamalı, **BCrypt** ile hash'lenmelidir.
5. JPA Auditing mekanizması, oluşturulan ve güncellenen kayıtlara o anki oturum açmış kullanıcının e-posta adresini otomatik olarak mühürlemelidir.
6. Tüm alt görevler tamamlanıp testleri geçmeden `PROGRESS.md`'de ilgili maddeler işaretlenemez.

