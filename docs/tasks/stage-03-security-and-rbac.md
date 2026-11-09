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
- [x] 1. `common.security.config.SecurityConfig`:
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
- [x] 2. `PasswordEncoder` Bean (`BCryptPasswordEncoder(12)`) ve `AuthenticationManager` Bean (`AuthenticationConfiguration.getAuthenticationManager()`).
- [x] 3. `common.security.service.SecurityService` (SpEL Sahiplik ve Rol Servisi):
  - `getAuthenticatedUser()`: `SecurityContextHolder`'dan aktif kullanıcıyı çeker; oturum yoksa `BaseException(MessageType.UNAUTHORIZED)` fırlatır (Fail-Secure).
  - `isAccountOwner(UUID userId)`: Aktif kullanıcı verilen `userId`'nin sahibi veya ADMIN ise `true` döner.
  - `isVenueOwner(UUID venueId)`: Aktif kullanıcı verilen mekanın oluşturanı (`createdBy == email`) veya ADMIN ise `true` döner.
  - `isEventOrganizer(UUID eventId)`: Aktif kullanıcı verilen etkinliğin sahibi (`event.userId == currentUser.id`) veya ADMIN ise `true` döner.
  - `isTicketOwner(UUID ticketId)`: Aktif kullanıcı verilen biletin sahibi (`ticket.userId == currentUser.id`) veya ADMIN ise `true` döner.
- [x] 4. Repository & Service Katmanı Destekleri:
  - `TicketRepository`: `Page<Ticket> findByUserIdAndEventId(UUID userId, UUID eventId, Pageable pageable)` sorgusu.
  - `SeatRepository`: `Page<Seat> findByEventIdAndStatus(UUID eventId, SeatStatus status, Pageable pageable)` sorgusu.
  - `VenueRepository`: `Page<Venue> findByNameContainingIgnoreCaseAndCityIgnoreCase(String name, String city, Pageable pageable)` sorgusu.
  - `TicketService` & `TicketServiceImpl`:
    - `getTickets(UUID userId, UUID eventId, Pageable pageable)`: `userId` verilmişse `isAccountOwner`, `eventId` verilmişse `isEventOrganizer` denetimi yapılır. Parametresiz çağrıda Admin tüm biletleri, diğer kullanıcılar yalnızca kendi biletlerini görür.
    - `getMyTickets(pageable)`: `getTickets(null, null, pageable)` metoduna delege eder.
  - `SeatService` & `SeatServiceImpl`:
    - `getSeats(UUID eventId, SeatStatus status, Pageable pageable)`: Etkinlik koltuklarını isteğe bağlı statü filtresiyle sayfalı getirir.
- [x] 5. Katı REST Normalizasyonu ve Controller Seviyesinde Metot Yetkilendirmeleri (`@PreAuthorize`):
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
- [x] 6. **Spring Boot 4 / Spring 7 Test Standartları:**
  - Mock bağımlılıklar için `@MockBean` yerine Spring 7 `@MockitoBean` (`org.springframework.test.context.bean.override.mockito.MockitoBean`) kullanılmalıdır.
  - `WebMvcTest` için `org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest` import edilmelidir.
- [x] 7. **TDD / RBAC, Sahiplik ve REST Normalizasyon Testleri:**
  - `SecurityServiceTest`: 8 birim testi (tüm sahiplik metotları, Admin üstünlüğü ve fail-secure istisnaları).
  - Normalize edilen controller uçları için birim/slice testlerinin güncellenmesi (`UserControllerTest`, `VenueControllerTest`, `EventControllerTest`, `SeatControllerTest`, `TicketControllerTest`, `SeatServiceTest`, `TicketServiceTest`).
  - `SecurityRbacTest`: 401 Unauthorized, 403 Forbidden (rol yetersizliği ve sahiplik ihlalleri), 200/201 Yetkili başarı senaryoları ve Public uç testleri.

---

### Görev 3.3.1: Aşama 3.3 Mimari ve Domain İyileştirmeleri (Refactoring & Enterprise Best-Practices)
- [x] 1. `SecurityService` Fail-Secure Parametre Validasyonu:
  - `isAccountOwner`, `isVenueOwner`, `isEventOrganizer`, `isTicketOwner` metotlarında hedef ID parametresi `null` geldiğinde sessizce `false` dönülmeyecek; `BaseException(MessageType.DATA_INTEGRITY_VIOLATION, "Target ID for authorization check cannot be null")` ile açık ve fail-secure istisna fırlatılacak.
- [x] 2. `EventCreateRequestDto` ve `EventService` Ad-Hoc Venue Temizliği:
  - Organizatörler kendi mekanlarını oluşturabildiği için `venueName` ve `venueAddress` alanları ile `@AssertTrue isVenueInfoValid()` validasyonu kaldırılacak.
  - `@NotNull UUID venueId` zorunlu tutulacak; `EventServiceImpl.createEvent` mekanı veritabanından çekip doğruluğunu kontrol edecek ve `venueName`, `venueAddress` değerlerini entity'ye mühürleyecek.
- [x] 3. Çok Katmanlı Mekan Görünürlüğü (Multi-Tenant Venue Visibility):
  - `GET /api/v1/venues` ucu için:
    - **ADMIN:** Tüm mekanları (global ve organizatör özel) listeler.
    - **ORGANIZER:** Yalnızca Admin tarafından oluşturulmuş genel/global mekanları (`createdBy == ADMIN` / `SYSTEM`) ve kendi oluşturduğu özel mekanları (`createdBy == currentOrganizer.email`) listeler.
    - **USER / Anonim:** Yalnızca Admin tarafından oluşturulmuş genel/global mekanları listeler.
- [x] 4. Mekan Benzersizlik (Uniqueness) Kriteri:
  - Mekan tekilliği yalnızca `name` yerine fiziksel gerçekliğe uygun olarak `city` ve `address` (büyük/küçük harf duyarsız ve trim edilmiş) bileşimi üzerinden tanımlanacak.
- [x] 5. Mekan Oluşturma Mükerrerlik Denetimi (createVenue Already-Exists Scoping):
  - **Admin isteklerinde:** Yalnızca Global Mekanlar arasında mükerrerlik denetlenecek (daha önce bir organizatörün özel olarak açtığı adres Admin'in resmi global mekan oluşturmasını engellemeyecek).
  - **Organizatör isteklerinde:** Hem Global Mekanlar hem de o organizatörün kendi mekanları taranacak (globalde veya kendi kataloğunda zaten varsa mükerrerlik engellenecek).
- [x] 6. `EventServiceImpl` Ölü Kod Temizliği & İptal Edilmemişleri Listeleme:
  - Controller'da karşılığı kalmayan `getEventsByStatus` kaldırılacak.
  - `EventFilterRequestDto` ve `EventSpecification` üzerinden arama yaparken, açıkça statü filtresi verilmemişse varsayılan olarak `status != CANCELLED` filtrelemesi uygulanacak (müşteri ekranında iptal edilmiş konserlerin gizlenmesi).
- [x] 7. `TicketController` Katı REST Ucu:
  - `POST /api/v1/tickets/purchase` kaldırılacak; standart RESTful kaynak oluşturma standardı olarak yalnızca `POST /api/v1/tickets` kullanılacak.
- [x] 8. Bilet Satın Almada Statü Ayrımı (`LOCKED` vs `SOLD`) ve Venue Güvencesi:
  - `TicketServiceImpl.purchaseTicket` metodunda:
    - Koltuk `SOLD` ise: `SEAT_ALREADY_RESERVED`.
    - Koltuk `LOCKED` ise: `SEAT_NOT_ELIGIBLE_FOR_LOCK` (10 dk ödeme kilit durumuna özel hata).
  - `event.getVenueName()` zorunlu olacağı için mapper dönüşündeki `"N/A"` ternary fallback'i kaldırılacak.
- [x] 9. `TicketFilterRequestDto` ve `TicketSpecification` (Criteria API) Geçişi:
  - Dağınık repository/servis metotları (`findByUserId`, `findByEventId`) yerine `TicketFilterRequestDto` (`userId`, `eventId`, `status`) ve `TicketSpecification` yazılarak esnek, birleşik sorgulama altyapısına geçilecek.
- [x] 10. Etkinlik Biletlerinde Rol ve Sahiplik Ayrımı (Role-Based Event Ticket Scoping):
  - Bir `eventId` ile bilet sorgulandığında:
    - Kullanıcı etkinliğin organizatörü veya Admin ise: O etkinliğe ait satılan **tüm biletleri** görebilir.
    - Kullanıcı standart `USER` ise: Yalnızca **kendisinin o etkinliğe ait biletlerini** görebilir (başkalarının biletlerine erişemez).
- [x] 11. `getMyTickets` Ölü Kod Temizliği:
  - Controller'da çağrılmayan ve doğrudan `getTickets` tarafından karşılanan `getMyTickets` metodu arayüz ve implementasyondan silinecek.
- [x] 12. Bilet İptal ve İade Ayrımı (`PENDING` -> `CANCELLED` & `COMPLETED` -> `REFUND_PENDING`):
  - `TicketStatus` enum'ına `CANCELLED` statüsü eklenecek.
  - `COMPLETED` bilet için `initiateRefund` çağrıldığında `REFUND_PENDING` yapılacak.
  - `PENDING` bilet iptal edildiğinde doğrudan `CANCELLED` yapılacak ve bağlı koltuk tekrar `SeatStatus.AVAILABLE` haline getirilecek.

---

### Görev 3.4: Organizatör ve Etkinlik Doğrulama İş Akışları (Verification Engine)
- [x] 1. İş Mantığı Kuralları:
  - `is_verified` alanı bir engelleme mekanizması değil, **güven rozeti ve arama filtresidir**.
  - Yeni kayıt olan organizatörler varsayılan olarak `is_verified = false` ile başlar; ancak etkinlik oluşturabilirler.
  - Etkinlik arama filtrelerinde (`GET /api/v1/events?isVerified=true`) son kullanıcılar yalnızca onaylı organizatörlerin etkinliklerini listeleyebilir.
  - Admin dilediği zaman organizatörü (`is_verified = true`) ve etkinliği (`is_verified = true`) onaylayabilir.
- [x] 2. Admin Yönetim Endpoint'leri:
  - `PATCH /api/v1/users/{id}/verify`: Admin'in organizatörü onaylaması (`@PreAuthorize("hasRole('ADMIN')")`).
  - `PATCH /api/v1/events/{id}/verify`: Admin'in etkinliği onaylaması (`@PreAuthorize("hasRole('ADMIN')")`).
- [x] 3. `MessageType` Güncellemeleri:
  - `ORGANIZER_NOT_VERIFIED(2004, "Organizer account is not verified by admin yet.")`
  - `ACCESS_DENIED(1005, "You do not have permission to access this resource.")`
  - `UNAUTHORIZED(1006, "Full authentication is required to access this resource.")`
  - `INVALID_CREDENTIALS(2005, "Invalid email or password.")`
- [x] 4. **TDD / Verification Testleri:**
  - Onaysız organizatörün etkinlik oluşturma denemesi iş kuralı testi.
  - Admin'in organizatör ve etkinlik onaylama servis ve controller testleri.

---

### Görev 3.5: Dinamik JPA Auditing (`AuditorAware` & SecurityContext Entegrasyonu)
- [x] 1. `common.auditing.AuditorAwareImpl` sınıfının güncellenmesi:
  - `SecurityContextHolder.getContext().getAuthentication()` nesnesinin kontrol edilmesi.
  - Eğer `authentication != null && authentication.isAuthenticated() && !(authentication instanceof AnonymousAuthenticationToken)` ise kullanıcının e-posta adresinin döndürülmesi (`authentication.getName()`).
  - Anonim dış istekler (`AnonymousAuthenticationToken`) için sistem kimliğiyle karışmaması adına `"anonymous"` döndürülmesi.
  - Güvenlik bağlamı boş olan sistem görevleri (DataInitializer, seeder, cron) için `"system"` döndürülmesi.
  - Doğrulanmamış veya kullanıcı adı bozuk/boş oturumlar için Fail-Secure kuralı gereği sessizce fallback atanmayıp `BaseException` (`UNAUTHORIZED` / `INVALID_TOKEN`) fırlatılması.
- [x] 2. JPA Auditing Doğrulaması:
  - Bir entity kaydedildiğinde (`User`, `Event`, `Ticket`), `created_by` ve `last_modified_by` sütunlarına giriş yapan kullanıcının e-postasının otomatik yazılması.
  - Anonim isteklerde `"anonymous"`, dahili görevlerde `"system"` yazılması; varlık güncellendiğinde `created_by` korunarak `last_modified_by` güncellenmesi.
- [x] 3. **TDD / AuditorAwareImplTest & JpaAuditingIntegrationTest:**
  - Mock SecurityContext altında oturum açmış kullanıcının e-posta adresinin dönmesi testi.
  - Anonymous kullanıcı durumunda `"anonymous"` dönmesi testi.
  - Boş SecurityContext durumunda `"system"` dönmesi testi.
  - Doğrulanmamış kimliklerde `BaseException(UNAUTHORIZED)` ve boş/bozuk kullanıcı adlarında `BaseException(INVALID_TOKEN)` fail-secure testleri.

---

### Görev 3.6: CORS ve Web Güvenlik Başlıkları (CORS & Security Headers)
- [x] 1. Yapılandırılabilir `CorsConfigurationSource` Bean'i ve Ortam Değişkeni Entegrasyonu:
  - `application.yaml` ve `.env.example` içerisine `CORS_ALLOWED_ORIGINS` (`cors.allowed-origins`) eklenmesi.
  - `allowedOrigins`: Yapılandırmadan gelen dinamik liste (varsayılan: `http://localhost:3000`, `http://localhost:5173`).
  - `allowedMethods`: `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `OPTIONS`.
  - `allowedHeaders`: `Authorization`, `Content-Type`, `X-Requested-With`, `Accept`, `Origin`, `Idempotency-Key`.
  - `exposedHeaders`: `Content-Disposition` (Aşama 6.5 PDF indirme için zorunlu), `Authorization`, `Idempotency-Key`.
  - `allowCredentials`: `true`.
  - `maxAge`: `3600L` (1 saatlik pre-flight önbellek).
- [x] 2. `SecurityConfig` Entegrasyonu ve Pre-flight (`OPTIONS`) Önceliği:
  - `http.cors(cors -> cors.configurationSource(corsConfigurationSource()))` yapılandırmasının filtre zincirine bağlanması.
  - Pre-flight (`OPTIONS`) isteklerinin `JwtAuthenticationFilter` öncesinde `CorsFilter` tarafından karşılanarak 401/403 almasının engellenmesi.
- [x] 3. HTTP Güvenlik Başlıkları (Security Headers) ve Swagger Uyumluluğu:
  - `X-Content-Type-Options: nosniff` (MIME sniffing engelleme).
  - `X-Frame-Options: DENY` (Clickjacking saldırılarını engelleme).
  - `Strict-Transport-Security` (HSTS - Prodüksiyonda HTTPS zorunluluğu).
  - `Referrer-Policy: strict-origin-when-cross-origin` (Hassas URL sızıntılarını engelleme).
  - `Permissions-Policy: geolocation=(), camera=(), microphone=()` (Gereksiz tarayıcı donanım kısıtlaması).
  - `Content-Security-Policy` (CSP - Swagger UI ve OpenAPI dokümantasyonunu kırmayacak biçimde `'self'`, `'unsafe-inline'` direktifleri ile).
- [x] 4. **TDD / SecurityHeadersTest (`@WebMvcTest`):**
  - İzinli origin (`http://localhost:3000`) ve izinsiz origin (`http://malicious-site.com`) ile CORS pre-flight (`OPTIONS`) testleri.
  - `Access-Control-Expose-Headers` ve `Max-Age` doğrulamaları.
  - Tüm HTTP güvenlik başlıklarının yanıt üzerinde doğrulanması.
  - Swagger UI uçlarının güvenlik başlıkları altında erişilebilirliğinin teyidi.

---

### Görev 3.7: Kaynak Güncellemeleri, Sahiplik Güvencesi ve Hesap Yönetimi (Resource Mutations & Account Management)
- [ ] 1. Kullanıcı Profil Güncelleme (`PUT /api/v1/users/{id}`):
  - `@PreAuthorize("@securityService.isAccountOwner(#id)")` yetki denetimi (Kullanıcı yalnızca kendisini, Admin herkesi güncelleyebilir).
  - `UserUpdateRequestDto` (`name`, `phoneNumber` vb. tanımlanacak; `role` ve `isVerified` kesinlikle içermez - Mass Assignment koruması).
  - `UserService.updateUser(UUID id, UserUpdateRequestDto requestDto)` implementasyonu ve MapStruct entegrasyonu.
- [ ] 2. Admin Kullanıcı Rolü Değiştirme (`PATCH /api/v1/users/{id}/role`):
  - `@PreAuthorize("hasRole('ADMIN')")` yetki denetimi.
  - `UserRoleUpdateRequestDto` (`@NotNull Role role`) ile kullanıcının rolünün (`USER` <-> `ORGANIZER` <-> `ADMIN`) güncellenmesi.
  - `UserService.updateUserRole(UUID id, UserRoleUpdateRequestDto requestDto)` implementasyonu.
- [ ] 3. Hesap Dondurma / Askıya Alma (`PATCH /api/v1/users/{id}/suspend`):
  - `@PreAuthorize("hasRole('ADMIN')")` yetki denetimi.
  - `User` entity'sine `boolean isSuspended = false` alanının eklenmesi ve Spring Security `UserDetails.isAccountNonLocked()` / `isEnabled()` ile bağlanması.
  - `MessageType.ACCOUNT_SUSPENDED(1011, "Account has been suspended. Please contact customer support.", HttpStatus.FORBIDDEN)` tanımı.
  - `CustomUserDetailsService` ve login akışında askıya alınmış hesapların engellenmesi.
- [ ] 4. Etkinlik Bilgileri Güncelleme (`PUT /api/v1/events/{id}`):
  - `@PreAuthorize("@securityService.isEventOrganizer(#id)")` yetki denetimi (Etkinliği yalnızca sahibi olan organizatör veya Admin güncelleyebilir).
  - `EventUpdateRequestDto` (`name`, `date`, `eventDetails`, `venueId`) validasyonları.
  - `EventService.updateEvent(UUID id, EventUpdateRequestDto requestDto)` implementasyonu.
- [ ] 5. Mekan Bilgileri Güncelleme (`PUT /api/v1/venues/{id}`):
  - `@PreAuthorize("@securityService.isVenueOwner(#id)")` yetki denetimi (Mekanı oluşturan veya Admin güncelleyebilir).
  - `VenueUpdateRequestDto` (`name`, `city`, `address`, `capacity`) validasyonları.
  - Şehir ve adres değişikliğinde 3.3.1'deki çok katmanlı tekillik (uniqueness scoping) kurallarının işletilmesi.
  - `VenueService.updateVenue(UUID id, VenueUpdateRequestDto requestDto)` implementasyonu.
- [ ] 6. **TDD / Birim, Slice ve RBAC Testleri:**
  - Sahiplik ihlallerinde 403 Forbidden (`SecurityRbacTest`).
  - `UserServiceTest`, `EventServiceTest`, `VenueServiceTest` servis katmanı güncelleme birim testleri.
  - `UserControllerTest`, `EventControllerTest`, `VenueControllerTest` MockMvc slice testleri.

---

## 3. Kabul Kriterleri (Definition of Done)
1. `./mvnw clean test` komutu tüm yeni güvenlik testleri dahil **0 hata** ile geçmelidir.
2. Token içermeyen veya geçersiz token içeren korumalı isteklere standart `ApiError` formatında **401 Unauthorized** dönmelidir.
3. Rolü yetersiz kullanıcıların (örn: USER rolünün Admin endpoint'ine gitmesi) isteklerine standart `ApiError` formatında **403 Forbidden** dönmelidir.
4. Kayıt olan kullanıcıların şifreleri veritabanına asla düz metin (plain text) yazılmamalı, **BCrypt** ile hash'lenmelidir.
5. JPA Auditing mekanizması, oluşturulan ve güncellenen kayıtlara o anki oturum açmış kullanıcının e-posta adresini otomatik olarak mühürlemelidir.
6. Tüm alt görevler tamamlanıp testleri geçmeden `PROGRESS.md`'de ilgili maddeler işaretlenemez.

