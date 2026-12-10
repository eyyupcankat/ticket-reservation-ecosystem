# 🚀 High-Concurrency Ticket Reservation Ecosystem - Master Blueprint

## 1. Proje Paket Yapısı (DDD / Bounded Context Approach)

```text
com.eyyupcankat.ticketreservation
├── common
│   ├── entity (BaseEntity, Auditable)
│   ├── exception (GlobalExceptionHandler, ApiError, BaseException, MessageType, ErrorMessage)
│   ├── response (ControllerResponse, GlobalResponseHandler, PageResponse)
│   ├── idempotency (annotation: @Idempotent, aspect: IdempotencyAspect)
│   ├── ratelimit (RateLimitFilter, TierBasedRateLimiter)
│   ├── auditing (AuditorAwareImpl)
│   └── config (SwaggerConfig, JacksonConfig, SecurityConfig, RedisConfig, KafkaConfig, RedissonConfig)
├── user
│   ├── entity (User)
│   ├── enums (Role)
│   ├── repository (UserRepository)
│   ├── dto (UserCreateRequestDto, UserResponseDto)
│   ├── mapper (UserMapper)
│   ├── service (UserService, UserServiceImpl)
│   └── controller (UserController)
├── venue
│   ├── entity (Venue, MongoVenueSeatMap)
│   ├── repository (VenueRepository, MongoVenueMapRepository)
│   ├── dto (VenueCreateRequestDto, VenueResponseDto)
│   ├── mapper (VenueMapper)
│   ├── service (VenueService, VenueServiceImpl, VenueSeatMapService)
│   └── controller (VenueController, VenueSeatMapController)
├── event
│   ├── entity (Event)
│   ├── enums (EventStatus, EventType)
│   ├── repository (EventRepository)
│   ├── specification (EventSpecification)
│   ├── dto (EventCreateRequestDto, EventResponseDto)
│   ├── mapper (EventMapper)
│   ├── service (EventService, EventServiceImpl)
│   └── controller (EventController)
├── seat
│   ├── entity (Seat)
│   ├── enums (SeatStatus)
│   ├── state (SeatState, AvailableSeatState, LockedSeatState, SoldSeatState)
│   ├── repository (SeatRepository)
│   ├── dto (SeatResponseDto)
│   ├── mapper (SeatMapper)
│   ├── service (SeatService, SeatServiceImpl, SeatGenerationService)
│   └── controller (SeatController)
├── ticket
│   ├── entity (Ticket, OutboxEvent)
│   ├── enums (TicketStatus, OutboxStatus)
│   ├── repository (TicketRepository, OutboxEventRepository)
│   ├── dto (TicketPurchaseRequestDto, TicketResponseDto, RefundRequestDto)
│   ├── mapper (TicketMapper)
│   ├── service (TicketService, TicketServiceImpl, OrderSagaOrchestrator, OutboxPublisherService)
│   └── controller (TicketController)
├── pricing
│   └── strategy (PricingStrategy, StandardPricingStrategy, EarlyBirdPricingStrategy, DemandSurgePricingStrategy)
├── report
│   ├── entity (EventReport)
│   ├── enums (ReportReason, ReportStatus)
│   ├── repository (EventReportRepository)
│   ├── dto (EventReportCreateRequestDto, EventReportResponseDto)
│   ├── mapper (EventReportMapper)
│   ├── service (EventReportService, EventReportServiceImpl)
│   └── controller (EventReportController)
├── payment
│   ├── client (IyzicoPaymentClient, IyzicoSubMerchantClient)
│   ├── scheduler (EscrowSettlementScheduler, RefundAnomalyDetectorScheduler)
│   └── service (PaymentService, PayoutService, SubMerchantService)
├── notification
│   ├── qrcode (QrCodeGeneratorService)
│   ├── pdf (PdfTicketGeneratorService)
│   └── kafka (KafkaEventProducerService, NotificationConsumerService, DeadLetterConsumerService)
└── graphql
    ├── resolver (VenueSeatMapGraphQLResolver)
    └── schema (schema.graphqls)
```

---

## 2. Veritabanı Mimarisi (ERD & Polyglot Persistence)

### A. RDBMS (PostgreSQL) - İlişkisel Şema

**Tüm tablolarda `BaseEntity` ortak kolonları:**
- `id` (UUID - Primary Key)
- `created_at` (TIMESTAMP NOT NULL)
- `updated_at` (TIMESTAMP NOT NULL)
- `created_by` (VARCHAR(255) - Email veya "SYSTEM")
- `last_modified_by` (VARCHAR(255) - Email veya "SYSTEM")
- `is_deleted` (BOOLEAN DEFAULT FALSE NOT NULL - Soft Delete)

**USERS Tablosu**
| Kolon | Veri Tipi | Açıklama / Kısıtlama |
| :--- | :--- | :--- |
| `id` | UUID | Primary Key |
| `email` | VARCHAR(255) | Unique, Not Null |
| `password` | VARCHAR(255) | Hashed (BCrypt) |
| `role` | ENUM | USER, ORGANIZER, ADMIN |
| `name` | VARCHAR(100) | Kullanıcı adı soyadı |
| `phone_number` | VARCHAR(20) | İletişim numarası |
| `is_verified` | BOOLEAN | Organizatör onay durumu |
| `is_suspended` | BOOLEAN | Hesap dondurulma bayrağı |
| `sub_merchant_type` | VARCHAR(30) | PERSONAL, PRIVATE_COMPANY, LIMITED_OR_JOINT_STOCK_COMPANY |
| `identity_masked` | VARCHAR(20) | KVKK uyumlu maskeli TCKN/VKN özeti (düz metin tutulmaz) |
| `iban_masked` | VARCHAR(34) | KVKK uyumlu maskeli IBAN özeti (düz metin tutulmaz) |
| `sub_merchant_key` | VARCHAR(255) | Iyzico Pazar Yeri alt üye işyeri anahtarı |
| `is_payout_frozen` | BOOLEAN | Refund surge / fraud durumunda hakediş ve etkinlik açma kilidi |
| `is_deleted` | BOOLEAN | Soft Delete bayrağı |

**VENUES Tablosu**
| Kolon | Veri Tipi | Açıklama / Kısıtlama |
| :--- | :--- | :--- |
| `id` | UUID | Primary Key |
| `name` | VARCHAR(255) | Sabit mekan adı (Örn: Zorlu PSM) |
| `city` | VARCHAR(100) | Şehir |
| `address` | TEXT | Açık adres |
| `is_deleted` | BOOLEAN | Soft Delete bayrağı |

**EVENTS Tablosu**
| Kolon | Veri Tipi | Açıklama / Kısıtlama |
| :--- | :--- | :--- |
| `id` | UUID | Primary Key |
| `organizer_id` | UUID (FK) | -> users.id |
| `venue_id` | UUID (FK) | -> venues.id (Nullable - Sabit mekan için) |
| `venue_name` | VARCHAR(255) | Ad-hoc mekan adı (venue_id null ise) |
| `venue_address` | TEXT | Ad-hoc mekan adresi (venue_id null ise) |
| `name` | VARCHAR(255) | Etkinlik adı |
| `date` | TIMESTAMP | Etkinlik başlangıç tarihi |
| `end_date` | TIMESTAMP | Etkinlik bitiş tarihi |
| `event_type` | JSONB | Dinamik detaylar (Sanatçı, Takımlar vb.) |
| `is_verified` | BOOLEAN | Admin onaylı etkinlik rozeti |
| `status` | ENUM | DRAFT, PUBLISHED, SUSPENDED, CANCELLED, COMPLETED |
| `is_deleted` | BOOLEAN | Soft Delete bayrağı |

**EVENT_REPORTS Tablosu**
| Kolon | Veri Tipi | Açıklama / Kısıtlama |
| :--- | :--- | :--- |
| `id` | UUID | Primary Key |
| `event_id` | UUID (FK) | -> events.id |
| `reporter_id` | UUID (FK) | -> users.id (Şikayet eden kullanıcı) |
| `reason` | ENUM | FAKE_EVENT, VENUE_MISMATCH, ORGANIZER_FRAUD, INAPPROPRIATE_CONTENT |
| `description` | TEXT | Kullanıcının şikayet açıklaması |
| `status` | ENUM | PENDING, AUTO_RESOLVED, DISMISSED, ACTIONED |
| `is_deleted` | BOOLEAN | Soft Delete bayrağı |

**SEATS Tablosu**
| Kolon | Veri Tipi | Açıklama / Kısıtlama |
| :--- | :--- | :--- |
| `id` | UUID | Primary Key |
| `event_id` | UUID (FK) | -> events.id |
| `seat_code` | VARCHAR(50) | Örn: "A-12", "VIP-1" |
| `price` | DECIMAL | Koltuğun baz fiyatı |
| `status` | ENUM | AVAILABLE, LOCKED, SOLD |
| `version` | BIGINT | @Version (Optimistic Locking) |

**TICKETS Tablosu**
| Kolon | Veri Tipi | Açıklama / Kısıtlama |
| :--- | :--- | :--- |
| `id` | UUID | Primary Key |
| `user_id` | UUID (FK) | -> users.id |
| `seat_id` | UUID (FK) | -> seats.id (Partial Unique Index: aktif biletler için benzersiz) |
| `event_id` | UUID (FK) | -> events.id |
| `purchase_price` | DECIMAL | Satın alınan anki kesin fiyat |
| `platform_commission` | NUMERIC(19,2) | %10 platform komisyonu (6.5 ödeme anında hesaplanır) |
| `organizer_net_amount` | NUMERIC(19,2) | %90 organizatör net payı (`subMerchantPrice`) |
| `qr_code_hash` | VARCHAR(255) | Kapı doğrulaması için benzersiz hash |
| `payment_trans_id` | VARCHAR(255) | İyzico'dan dönen dekont/işlem id |
| `payment_item_trans_id` | VARCHAR(255) | İyzico escrow item işlem kimliği |
| `payout_status` | ENUM | HELD, APPROVED, FROZEN, REFUNDED |
| `escrow_approved_at` | TIMESTAMP | Escrow hakediş onay zamanı |
| `used_at` | TIMESTAMP | Turnike giriş (QR doğrulama) zamanı |
| `status` | ENUM | PENDING, COMPLETED, CANCELLED, USED, REFUND_PENDING, REFUNDED, REFUND_FAILED |

**OUTBOX_EVENTS Tablosu (Transactional Outbox Pattern)**
| Kolon | Veri Tipi | Açıklama / Kısıtlama |
| :--- | :--- | :--- |
| `id` | UUID | Primary Key |
| `aggregate_type` | VARCHAR(50) | Örn: "TICKET", "PAYMENT", "AUTH" |
| `aggregate_id` | UUID | İlgili entity ID |
| `event_type` | VARCHAR(100) | Örn: "TicketPurchasedEvent", "AuthOtpRequestedEvent" |
| `payload_json` | TEXT | Kafka mesaj içeriği (JSON) |
| `priority` | INTEGER | Olay önceliği (Varsayılan: 0, OTP gibi kritik olaylar: 10) |
| `retry_count` | INTEGER | Başarısız Kafka gönderim deneme sayacı |
| `next_retry_at` | TIMESTAMP | Exponential backoff sonrası bir sonraki deneme zamanı |
| `last_error` | TEXT | Son başarısız gönderim hata detayı |
| `processed_at` | TIMESTAMP | Kafka'ya başarıyla iletildiği zaman |
| `status` | ENUM | PENDING, SENT, FAILED |
| `created_at` | TIMESTAMP | Olay oluşma zamanı |

### B. NoSQL (MongoDB)
- **`venue_seat_maps` Collection:** 50.000 koltuklu devasa salon krokileri (`_id`, `venue_id`, `layout_json`).

### C. In-Memory Store (Redis)
- **Distributed Lock Key:** `lock:seat:{seat_id}` ve `lock:scheduler:seat-expiration` (Redisson ile aynı koltuğa eşzamanlı istekleri ve multi-instance cron çakışmalarını engelleme).
- **Hold Lock Key:** `hold:seat:{seat_id}` (TTL: 600 sn - Ödeme ekranındaki 10 dakikalık geçici kilit ve O(1) Fast-Fail ön-elemesi).
- **Idempotency Key:** `idempotency:{userId}:{method}:{uri}:{key}` (TTL: 120 sn - Çift çekim ve mükerrer istek engelleme).
- **Rate Limit Keys:** `bucket:ratelimit:{tier}:{ip_or_user}` (Token Bucket kota takibi).
- **Token Blacklist Keys:** `blacklist:token:{jti}` (Tek cihaz logout Access/Refresh token iptali) ve `blacklist:user:{email}:revoked_before` (Tüm cihazlardan çıkış zaman damgası).
- **Read Cache Keys:** `events::{eventId}` (5 dk sabit TTL, `maxIdleTime = 0`) ve `venues::{venueId}` (10 dk sabit TTL, `maxIdleTime = 0`) — Cache-Aside okuma önbelleği ve `setTransactionAware(true)` ile commit sonrası `@CacheEvict`.
- **Kafka Consumer Idempotency Keys:** `kafka:processed:{consumerGroup}:{outboxEventId}` (İki aşamalı atomik koruma: başlangıçta `SET NX EX 60` `"PROCESSING"`, başarıda `SET EX 86400` `"DONE"`, hata anında `DEL` — pod crash sessiz kaybı ve `.DLT` replay bloklanması önlenir; Redis kesintisinde fail-secure retry/DLT).
- **2FA OTP Keys:** `otp:{purpose}:{email}` (SHA-256 hash, TTL: 300 sn), `otp:attempts:{purpose}:{email}` (max 5 yanlış deneme koruması) ve `otp:cooldown:{purpose}:{email}` (60 sn e-posta bazlı resend cooldown).

---

## 🎒 CEBİMİZE KOYDUKLARIMIZ (Taviz Verilmeyecek Mimari Kurallar)
*Eğer aşağıdaki konular atlanarak doğrudan standart kod yazımına geçilirse, geliştirme durdurulacak ve bu listeye dönülecektir.*

- [ ] **Test-Driven Development (TDD) Zorunluluğu:** Testler koddan sonra yazılmayacak. Servis iş kuralları ve Controller uçları yazılmadan önce, özellikle "Aynı koltuğa çift tıklama" gibi kritik senaryoların Unit ve Integration testleri önceden yazılıp kırmızıdan yeşile (Red-Green) geçirilecek.
- [ ] **Özelleştirilmiş Hata Yönetimi (Exception Handler) Çatışması:** Custom error metotları ile standart ApiError response objeleri arasındaki yapısal çakışma es geçilmeyecek. Veritabanı constraint hataları dahil tüm exception'lar tek bir global standartta (`ApiError<T>`) istemciye dönülecek.
- [ ] **Race Condition / Optimistic Locking:** `seats` tablosundaki `@Version` anotasyonu süs olarak kalmayacak. Aynı anda iki kişinin aynı koltuğu almaya çalıştığı senaryo (OptimisticLockException) bilinçli olarak tetiklenip, servis katmanında yakalanacak.
- [ ] **DDD İzolasyonu ve Mikroservis Vizyonu:** Klasörler (ticketing, payment vs.) birbirinin içine girmeyecek. Sınırlar (Bounded Context) kesin çizilmiş olarak kodlanacak.
- [ ] **Doğrudan Dış Ödeme (İyzico) Akışı:** Cüzdan (Wallet) yapısı kullanılmayacak. Bilet satışı doğrudan dış ödeme servisinin HTTP cevaplarına bağlanacak ve dönen dekont numarası veritabanına işlenecek.
- [ ] **10 Dakika Kilit Kuralı:** Kullanıcı ödeme sayfasına gittiğinde koltuk `LOCKED` statüsüne geçecek. Bu kilitleri 10 dakika sonra geri açacak asenkron mekanizma kesinlikle kurgulanacak.
- [ ] **Asenkron İade (Refund) Süreci:** İade butonuna basıldığında bilet sadece statü değiştirmeyecek (`REFUND_PENDING`). Arka planda ödeme servisiyle konuşup sonucu statüye yansıtacak asenkron akış tasarlanacak.
- [ ] **AOP Tabanlı Idempotency:** Ödeme (`/purchase`) ve iade (`/refund`) uçlarında çift tıklama ve ağ kesintisi kaynaklı mükerrer bilet/çekim riskleri `@Idempotent` + Redis ile tamamen önlenecek.
- [ ] **Transactional Outbox & Dual-Write Güvenliği:** DB commit olup Kafka çöktüğünde mesaj kaybını önlemek için doğrudan Kafka çağrısı yerine Outbox tablosu + Scheduler Poller mimarisi uygulanacak.
- [x] **Mekan Çakışma Önleme Güvencesi (Zero-Conflict Scheduling):** Global mekanlarda aynı zaman aralığına (`date` - `end_date`) birden fazla etkinlik tanımlanamaz. Servis katmanı overlap sorgusu ile çakışmayı tespit edip doğrudan `409 Conflict` fırlatmalıdır.
- [x] **Topluluk Denetimi ve Fail-Secure Otomatik Askıya Alma (Auto-Suspension):** Bir etkinliğe gelen kullanıcı fraud bildirimleri belirlenen eşik değerini (min 5 bağımsız rapor) aştığı anda, etkinlik insan onayı beklenmeksizin State Pattern ile anında `SUSPENDED` statüsüne geçer ve bilet satışı dondurulur.
- [ ] **No-Wallet Escrow & Anomali Korumalı Hakediş:** Organizatör payları asla yerel veritabanında cüzdan bakiyesi olarak tutulmaz. Iyzico pazar yeri havuzunda bekletilir. Ani iade dalgası (Refund Surge) veya fraud anomalisi tespit edilen etkinliklerin para aktarımı sistem tarafından otomatik olarak dondurulur.
- [x] **Toplu Koltuk Üretimi (Batch Insert):** 50.000 koltuk JPA ile tek tek `save()` edilmeyecek; `JdbcTemplate.batchUpdate()` ile optimize SQL batch'i olarak basılacak.
- [x] **JPA Auditing (Email Bazlı):** Kayıtların kim tarafından oluşturulduğu/değiştirildiği `AuditorAware<String>` ile kullanıcı emaili olarak tutulacak.
- [x] **Soft Delete Politikası:** Silme işlemlerinde FK bütünlüğünü korumak adına `@SQLDelete` ve `@SQLRestriction` ile mantıksal silme uygulanacak.

---

## 4. Mantıklı Uygulama Yol Haritası (Basitten Zora)

### 🎯 AŞAMA 1: Temel Altyapı ve Veri Katmanı (Scaffolding)
* [x] **1.1 Konteyner Kurulumu:** `docker-compose.yml` (PostgreSQL, MongoDB, Redis, Kafka).
* [x] **1.2 Veritabanı Göçü (Flyway):** `src/main/resources/db/migration/V1__init_schema.sql` (PostgreSQL tabloları).
* [x] **1.3 Common & BaseEntity:** `BaseEntity` (abstract class: `id` UUID, `createdAt`, `updatedAt`, `@MappedSuperclass`).
* [x] **1.4 Entity ve Enum'lar:** `User`, `Venue`, `Event`, `Seat`, `Ticket` entity sınıflarının ve enum'ların yazılması.
* [x] **1.5 Repository Katmanı:** JPA ve MongoDB Repository interface'lerinin oluşturulması.
* [x] **1.6 DB İndeksleme ve Sorgu Optimizasyonu (Flyway V2):** `seats`, `events` ve `tickets` tabloları için composite indekslerin (`V2__add_indexes.sql`) kurgulanması.

### 🎯 AŞAMA 2: Ortak Altyapı, Standart CRUD, DTO, Mapper, Hata Yönetimi ve TDD
* [x] **2.1 Ortak Hata ve Yanıt Altyapısı (ve Testleri):** `MessageType`, `ErrorMessage`, `BaseException`, `ApiError`, `GlobalExceptionHandler`, `GlobalResponseHandler`, `PageResponse<T>` sınıflarının kurulması ve MockMvc/Unit testlerinin yazılması.
* [x] **2.2 Flyway V3 DB Göçü & Soft Delete / Outbox Şeması:** `V3__add_audit_soft_delete_and_outbox.sql` ile `users`, `venues`, `events`, `seats`, `tickets` tablolarına `created_by`, `last_modified_by`, `is_deleted` kolonlarının eklenmesi ve `outbox_events` tablosunun açılması.
* [x] **2.3 BaseEntity ve Entity Güncellemeleri:** `BaseEntity`'ye `isDeleted`, `createdBy`, `lastModifiedBy` alanlarının eklenmesi; entity'lere Hibernate 6 `@SQLDelete` ve `@SQLRestriction("is_deleted = false")` anotasyonlarının eklenmesi ve `OutboxEvent` entity/enum'ının yazılması.
* [x] **2.4 DTO, Validation ve MapStruct (ve Mapper Testleri):** `User`, `Venue`, `Event`, `Seat`, `Ticket` için Request/Response DTO'larının Jakarta validation (`@NotBlank`, `@Email`, `@Future` vb.) ile yazılması, MapStruct mapper'larının (`UserMapper`, `VenueMapper`, `EventMapper`, `SeatMapper`, `TicketMapper`) tanımlanması ve null-safety testlerinin yapılması.
* [x] **2.5 Repository Katmanı (ve DataJpa Testleri):** Spring Data JPA arayüzlerinin (`UserRepository`, `VenueRepository`, `EventRepository`, `SeatRepository`, `TicketRepository`, `OutboxEventRepository`) ve özel sorguların (JPQL/Derived) tanımlanıp `@DataJpaTest` ile test edilmesi.
* [x] **2.6 Servis Katmanı ve TDD (Unit Tests):** `UserService`, `VenueService`, `EventService`, `SeatService`, `TicketService` iş mantıklarının kurulması ve JUnit 5 + Mockito unit testlerinin yazılması.
* [x] **2.7 REST Controller Katmanı (ve MockMvc Testleri):** `/api/v1/users`, `/api/v1/venues`, `/api/v1/events`, `/api/v1/seats`, `/api/v1/tickets` uçlarının yazılması ve `@WebMvcTest` ile test edilmesi.
* [x] **2.8 MongoDB Salon Krokisi Servis Katmanı:** `MongoVenueSeatMap` dökümanı, `MongoVenueMapRepository` ve `VenueSeatMapService` ile 50.000 koltuklu JSON salon krokilerinin kaydedilmesi ve getirilmesi uçları (`/api/v1/venues/{id}/seat-map`) ve testleri.
* [x] **2.9 Toplu Koltuk Üretimi (Bulk Seat Generation):** `SeatGenerationService` ile `JdbcTemplate.batchUpdate()` kullanılarak 50.000 koltuğun optimize SQL batch ile veritabanına basılması ve performans/bütünlük testi.
* [x] **2.10 Sayfalama ve Dinamik Filtreleme (Specification & Criteria API):** `EventFilterRequestDto`, `EventSpecification` (büyük/küçük harf duyarsız isim/mekan, esnek tarih aralığı, statü, organizatör, onay filtreleri) ve sayfalanmış (`PageResponse<EventResponseDto>`) `/api/v1/events` ucu ile kapsamlı testleri.
* [x] **2.11 Geliştirme Verisi Tohumlama (DataInitializer):** `DataInitializer` (`@Profile("dev")` `CommandLineRunner`) ile 1 admin, 2 organizatör, 3 mekan (biri MongoDB krokili) ve 1 konser verisinin otomatik tohumlanması.
* [x] **2.12 Swagger / OpenAPI Dokümantasyonu:** SpringDoc OpenAPI entegrasyonu ile tüm CRUD API uçlarının belgelenmesi.

### 🎯 AŞAMA 3: Güvenlik, Denetim ve Rol Yönetimi (Security, RBAC & Auditing)
* [x] **3.1 Spring Security & JWT (Access & Refresh Token Altyapısı):** `JwtProperties`, `JwtTokenProvider` (15 dk Access Token & 24 saat Refresh Token üretimi/doğrulaması), `JwtAuthenticationFilter`, `AuthEntryPointJwt`, `CustomAccessDeniedHandler` kurulumu ve TDD birim testlerinin yazılması.
* [x] **3.2 Kimlik Doğrulama Servisi ve Auth Controller (Authentication Flow & Refresh Token):** Auth DTO'ları (`AuthLoginRequestDto`, `AuthRegisterRequestDto`, `RefreshTokenRequestDto`, `AuthResponseDto`), `CustomUserDetailsService`, `AuthService` & `AuthServiceImpl`, `AuthController` (`/register`, `/login`, `/refresh`, `/me`), BCrypt parola hashleme ve kapsamlı MockMvc/Unit testlerinin yazılması.
* [x] **3.3 Rol ve Sahiplik Bazlı Erişim Denetimi (RBAC, Ownership & REST Normalizasyonu):** `USER`, `ORGANIZER`, `ADMIN` rolleri ve SpEL tabanlı `SecurityService` sahiplik denetimleri (`isAccountOwner`, `isVenueOwner`, `isEventOrganizer`, `isTicketOwner`) ile `@PreAuthorize` koruması; tüm controller uçlarının kurallı REST standartlarına dönüştürülmesi ve kapsamlı 401/403 MockMvc birim testleri.
* [x] **3.3.1 Mimari ve Domain İyileştirmeleri (Refactoring & Enterprise Best-Practices):** Multi-tenant mekan görünürlüğü, adres bazlı mekan tekilliği, Criteria API bilet sorgulama (TicketFilterRequestDto/TicketSpecification), PENDING bilet iptali (CANCELLED) ve fail-secure validasyonlar.
* [x] **3.4 Doğrulama (Verify) Akışları (ve İş Kuralı Testleri):** Admin'in organizatör ve etkinlik onaylama (`is_verified`) mantığının kodlanıp onaylı/onaysız filtreleme testlerinin yapılması.
* [x] **3.5 JPA Auditing (`AuditorAware` & SecurityContext Entegrasyonu):** `AuditorAwareImpl` ile aktif kullanıcının e-postasının `@CreatedBy` ve `@LastModifiedBy` alanlarına otomatik yazılması; anonim isteklerde "anonymous", dahili sistemde "system" kimlik ayrımı, bozuk oturumlarda fail-secure istisna fırlatma ve kapsamlı TDD testleri.
* [x] **3.6 CORS ve Web Güvenlik Başlıkları:** Dinamik `CorsConfigurationSource` (allowed/exposed headers, origins, pre-flight), filtre zincirinde `CorsFilter` önceliği ve Web Security Headers (`CSP`, `HSTS`, `Frame-Options`, `Referrer-Policy`, `Permissions-Policy`) yapılandırması ve WebMvcTest doğrulaması.
* [x] **3.7 Kaynak Güncellemeleri, Sahiplik Güvencesi ve Hesap Yönetimi:** `PUT /api/v1/users/{id}`, `PATCH /api/v1/users/{id}/role`, `PATCH /api/v1/users/{id}/suspend`, `PUT /api/v1/events/{id}` ve `PUT /api/v1/venues/{id}` uçlarının SpEL sahiplik denetimleri (`isAccountOwner`, `isVenueOwner`, `isEventOrganizer`) ve RBAC kurallarıyla yazılması ve testleri.

### 🎯 AŞAMA 4: Tasarım Kalıpları (Design Patterns), Gelişmiş Domain ve Fraud Önleme
* [x] **4.1 State Pattern ve Statü Geçiş Uçları (ve Durum Geçiş Testleri):** Koltuk (`AVAILABLE`, `LOCKED`, `SOLD`, `BLOCKED`) ve Etkinlik (`DRAFT`, `PUBLISHED`, `SUSPENDED`, `CANCELLED`, `COMPLETED`) durum geçişlerinin State kalıbı ile kurgulanıp geçersiz geçiş (IllegalState) testlerinin yazılması; `PATCH /api/v1/events/{id}/status` ve `PATCH /api/v1/seats/{id}/status` saf REST statü uçlarının açılması.
* [x] **4.2 Strategy Pattern (ve Dinamik Fiyatlandırma Testleri):** `PricingStrategy` interface'i ile `Standard`, `EarlyBird` ve `DemandSurge` algoritmalarının yazılıp formül doğrulama testlerinin yapılması.
* [x] **4.3 JSONB Entegrasyonu (ve Persistence Testleri):** PostgreSQL `event_type` sütunu için Jackson mapping konfigürasyonlarının yapılıp `@DataJpaTest` ile test edilmesi.
* [x] **4.4 Algoritmik Mekan Çakışma Önleyici (Venue Scheduling Conflict Engine):** Global mekanlar için çakışan saat/tarih aralıklarında (`date` - `end_date`) çift rezervasyonu engelleyen overlap sorgusu (`existsConflictingEvents`) ile `409 CONFLICT` koruması ve sınır (boundary condition) testleri.
* [x] **4.5 Topluluk Tabanlı Güvenlik & Fraud Bildirim Sistemi (Event Reporting & Auto-Suspension):** Flyway V7 ve V8 ile `event_reports` tablosunun ve `is_verified_buyer` kolonunun açılması, `POST /api/v1/events/{id}/reports` ucu, doğrulanmış biletli şikayet eşiği (Threshold: 5 doğrulanmış rapor) aşıldığında State Pattern ile etkinliğin otomatik `SUSPENDED` statüsüne geçirilerek bilet satışının dondurulması, organizatör maskeleme gizliliği ve birim/entegrasyon testleri.

### 🎯 AŞAMA 5: Yüksek Eşzamanlılık, Redis Distributed Lock, Idempotency & Rate Limiting
* [x] **5.1 Redisson Entegrasyonu (ve Kilit Testleri):** `RedissonClient` konfigürasyonu, `DistributedLockService` yazılması ve kilit alma/bırakma testlerinin yapılması.
* [x] **5.2 Redis TTL & Kilit Mekanizması (ve Asenkron Kilit Açma Testleri):** Ödeme ekranındaki 10 dakikalık `LOCKED` durumu ve TTL süresi bitince otomatik kilit açma mantığının test edilmesi.
* [x] **5.3 Bilet Satın Alma - Kilit El Sıkışması, Katı Rezervasyon ve Optimistic Locking (ve Race Condition Testleri):** Katı rezervasyon kuralı (Hold-Before-Purchase), `TicketPurchaseTransactionDelegate` ile kilit izolasyonu, IDOR güvenlik doğrulaması, `@Version` Optimistic Locking ve eşzamanlı çift istek testlerinin yazılması.
* [x] **5.4 AOP Tabanlı Idempotency Mekanizması:** `@Idempotent` özel anotasyonu ve `IdempotencyAspect` ile `/purchase` ve `/refund` uçlarında mükerrer çekim engelleme testleri.
* [x] **5.5 Kademeli Rate Limiting (Redisson RRateLimiter):** Tier 1 (120 req/dk), Tier 2 (10 req/dk) ve Tier 3 (10 sn'de 5 req) limit kontrollerinin, TTL yönetiminin ve 429 Too Many Requests testlerinin yazılması.
* [x] **5.6 Redis Token Blacklist & Güvenli Çıkış (Single-Device & Global Logout):** `POST /api/v1/auth/logout` (tek cihaz: Access + Refresh `jti` blacklist), `POST /api/v1/auth/logout-all` (tüm cihazlar: saniye bazlı `revoked_before` + `iat < revoked_before`) ve `JwtAuthenticationFilter` / refresh akışı zombie token engelleme testleri.
* [x] **5.7 Redis Dayanıklılık, Fast-Fail Hold & Dağıtık Scheduler Sertleştirme (Resilience & Hardening):** `hold:seat:{seatId}` O(1) Fast-Fail ön-elemesi ve merkezi hold temizliği, `SeatLockExpirationScheduler` için leader-only dağıtık kilit + `Pageable` batch temizliği ve Redis kesintilerinde (`RedisException`) güvenlik/eşzamanlılık katmanlarında fail-closed HTTP 503 yönetimi testleri.
* [x] **5.8 Redis Okuma Önbelleği (Read Caching — Cache-Aside, Invalidation & Fail-Open):** `JsonJacksonCodec(objectMapper.copy())`, sabit TTL (`maxIdleTime = 0`) ve `setTransactionAware(true)` ile `Event` (5 dk) ve `Venue` (10 dk) detay sorgularında `@Cacheable`; mutasyonlarda (overload ve `EventService` üzerinden DDD uyumlu fraud auto-suspension dahil) `@CacheEvict`; Redis kesintisinde `CacheErrorHandler` ile Fail-Open (DB fallback) ve `IdempotencyAspect` post-commit dual-write sertleştirmesi testleri.

### 🎯 AŞAMA 6: Dağıtık Sistemler (Ödeme, KYC, Outbox, Kafka, DLQ, Saga, Escrow, QR/PDF, GraphQL & 2FA)
* [x] **6.1 İyzico Ödeme İstemcisi, DIP Mod Geçişi & Programatik Resilience4j:** `PaymentClient` (DIP) ile `IyzicoPaymentClient` (`live`) + `MockPaymentClient` (`dev`/`mock`), Spring Boot 4.1.0 uyumlu programatik `CircuitBreakerRegistry`/`RetryRegistry` ve WireMock ağ kesintisi/fallback testleri.
* [x] **6.2 Sıfır-İnsan Otomatik KYC, KVKK Tokenization & Partial Unique Index (Flyway V10):** `V10` ile `users` tablosuna KVKK tokenization alanları (`sub_merchant_key`, `identity_masked`, `iban_masked`, `is_payout_frozen`), `tickets` tablosuna escrow/komisyon/turnike alanları (`platform_commission`, `organizer_net_amount`, `payment_item_trans_id`, `payout_status`, `escrow_approved_at`, `used_at`) ve `uk_tickets_active_seat` Partial Unique Index eklenmesi; `POST /api/v1/users/sub-merchant` ucu ve testleri.
* [x] **6.3 Transactional Outbox Pattern & Kafka Producer (Flyway V11):** `V11` ile `outbox_events` tablosuna `priority` (OTP Head-of-Line Blocking önleme), `next_retry_at` (exponential backoff) ve poller kolonlarının (`retry_count`, `last_error`, `processed_at`) eklenmesi; leader-only `OutboxPublisherService` ile öncelik sıralı (`priority DESC, created_at ASC`), kayıt bazlı kısa transaction izolasyonlu, tip-güvenli topic eşlemeli (`ticket-refunded`, `payment-compensation-failed` dahil) ve standart Kafka Header'lı (`X-Outbox-Event-Id`, `X-Event-Type`) `acks=all` + `enable.idempotence=true` Kafka aktarım testleri.
* [x] **6.4 Kafka Consumer, Retry & Dead Letter Queue (DLQ / DLT):** `DefaultErrorHandler` + `DeadLetterPublishingRecoverer` ile 3 retry, not-retryable serileştirme hatalarının doğrudan `.DLT` konusuna yönlendirilmesi ve `DeadLetterConsumerService` için sonsuz döngü önleyen ayrı `dltKafkaListenerContainerFactory`; `NotificationConsumerService`'in `EmailSenderService` (DIP + varsayılan `LoggingEmailSenderService`) ile bildirim/alarm konularını (`ticket-purchased`, `ticket-refunded`, `auth-otp-requested`, `refund-surge-alert`, `payment-compensation-failed`) dinlemesi; iki aşamalı atomik Redis idempotency (`"PROCESSING"` [60s] $\rightarrow$ `"DONE"` [24h], hata anında `DEL`, Redis kesintisinde fail-secure retry/DLT) testleri.
* [ ] **6.5a Satın Alma Saga Orchestrator (Kısa Kilitli 3 Fazlı Satın Alma & Zombi `PENDING` Temizleyici):** `TicketStatus.USED`/`REFUND_*` enum hazırlığı; Faz 1'de KYC, %10/%90 komisyon hesabı, <2 dk hold tolerans uzatması, `uk_tickets_active_seat` çakışmasında `409 TICKET_PURCHASE_IN_PROGRESS` eşlemesi ve kısa mutex; Faz 2'de lock/tx dışı İyzico (`subMerchantKey`/`subMerchantPrice`/`conversationId=ticketId`); Faz 3a'da kriptografik `qr_code_hash` üretimi ve kilit yeniden doğrulaması; Faz 3b'de mutex/tx bırakıldıktan sonra otomatik refund kompanzasyonu; `StalePendingTicketScheduler` ile **Keyset Pagination** tabanlı zombi `PENDING` temizliği + hayalet çekim görünürlüğü için atomik `PaymentCompensationFailedEvent` Outbox alarmı testleri.
* [ ] **6.5b Asenkron Bilet İade Akışı & Event Choreography (`POST /refund` & `RefundEventConsumer`):** `@Idempotent` korumalı, `payoutStatus == HELD` ve etkinlik durumu (`PUBLISHED` başlama öncesi; `CANCELLED`/`SUSPENDED` tarih şartı olmadan; `COMPLETED` reddi) kontrollü iade ucu; `RefundEventConsumer` ile 5xx retry, "already refunded" idempotency, 4xx `REFUND_FAILED` ayrımı, `SoldSeatState.releaseForRefund` (`SOLD -> AVAILABLE`) ve `TicketRefundedEvent` Event Choreography testleri.
* [ ] **6.6 Otomatik Escrow Hakediş Motoru (Automated Payout Scheduler):** Leader-only dağıtık kilitli `@Scheduled` `EscrowSettlementScheduler` ile `event.status IN ('PUBLISHED', 'COMPLETED')` (`SUSPENDED`/`CANCELLED` hariç), `end_date + 48 saat` geçmiş ve açık fraud raporu olmayan biletlerin 6.5a'da kalıcılaştırılan %10 komisyon / %90 net hakediş tutarları doğrulanarak `approvePaymentTransaction` onayı ("already approved" retry idempotency dahil) ve **Keyset Pagination** (`WHERE id > :lastId`, `Limit.of(200)`) batch testleri.
* [ ] **6.7 İade Dalgası (Refund Surge) & Anomali Tespit Motoru:** Yalnızca aktif (`event.status = 'PUBLISHED'`) etkinlikleri ve gerçekten satılmış bilet paydasını (`PENDING`/`CANCELLED` hariç) tarayarak hem alarm spam'ini önleyen hem de dondurulmuş organizatörün diğer aktif etkinliklerini kör noktada bırakmayan leader-only scheduler; minimum hacim ($\ge 10$ bilet) ve %20+ iade oranında `isPayoutFrozen = true`, ilgili etkinliğin `PayoutStatus.FROZEN` + `EventService` üzerinden DDD uyumlu `SUSPENDED` + cache evict, yeni etkinlik açma kilidi (`403`), admin unfreeze sonrası `FROZEN -> HELD` dönüşümü ve Outbox `RefundSurgeAlertEvent` alarm testleri.
* [ ] **6.8 QR Kod, PDF Bilet Üretim Motoru & Turnike Giriş Kontrolü:** 6.5a'da üretilen `qr_code_hash` (`uk_tickets_qr_code_hash` partial unique index ile) üzerinden `QrCodeGeneratorService` (ZXing) ve `PdfTicketGeneratorService` (OpenPDF), `TIER_2` Rate Limit ve `GlobalResponseHandler` `byte[]` istisnalı `GET /api/v1/tickets/{id}/pdf` ucu ile `SUSPENDED`/`CANCELLED` etkinlikleri reddeden atomik çift giriş korumalı `POST /api/v1/tickets/validate-qr` (`TicketStatus.USED`) testleri.
* [ ] **6.9 GraphQL Katmanı (ve Query Testleri):** Yapısal alanlar (`blocks`/`sections`/`rows`, `block` filtresi) ile over-fetching önleyen salon krokisi ve sayfalanmış/üst limitli `eventSeats` sorgusu için Spring for GraphQL şeması (`schema.graphqls`), DIP uyumlu `VenueSeatMapGraphQLResolver` ve `BaseException` ile Spring Security (`AccessDeniedException`/`AuthenticationException`) hatalarını güvenli sınıflandıran fail-secure `GraphQlExceptionResolver` testleri.
* [ ] **6.10 Asenkron E-posta Bildirimleri ve 2FA Korumalı Şifre Yönetimi:** 6.4'te tanımlanan `EmailSenderService` (DIP) arayüzüne `SmtpEmailSenderServiceImpl` eklenmesi (consumer refactor'u olmadan) ile `TicketPurchasedEvent`, `TicketRefundedEvent`, `AuthOtpRequestedEvent` (Outbox `priority = 10`, `SENT` sonrası payload `"[REDACTED]"` maskelemesi ve `auth-otp-requested` topic `retention.ms=600000`), `RefundSurgeAlertEvent` ve `PaymentCompensationFailedEvent` bildirim/alarmları; Redis SHA-256 hash'li OTP + 60 sn e-posta bazlı resend cooldown + max 5 deneme koruması, `PATCH /api/v1/auth/change-password`, user-enumeration korumalı `POST /api/v1/auth/forgot-password`, `POST /api/v1/auth/reset-password`, `TokenBlacklistService.revokeAllUserTokens` entegrasyonu ve Tier 3 Rate Limit testleri.

### 🎯 AŞAMA 7: Testler, Yük Testi ve Gözlemlenebilirlik (Testing & Observability)
* [ ] **7.1 Uçtan Uca Entegrasyon Testleri (Testcontainers):** Gerçek Docker konteynerleri (PostgreSQL, Redis, Kafka) üzerinde 10.000 eşzamanlı istek kilit ve sipariş testlerinin yazılması.
* [ ] **7.2 k6 Concurrency Yük Testi (Load Benchmark):** `load-test/seat-lock-benchmark.js` scripti ile eşzamanlı 1.000 sanal kullanıcı (VU) yük testi ve Redisson kilidinin doğrulanması.
* [ ] **7.3 Actuator & Prometheus Metrik Doğrulaması:** Performans metriklerinin ve sağlık uçlarının (`/actuator/health`, `/actuator/prometheus`) doğrulanması.
* [ ] **7.4 Analitik, Raporlama ve Gösterge Paneli (Analytics & Dashboard):** Tekil etkinlik analitiği (`GET /api/v1/events/{id}/analytics`), organizatörün tüm etkinliklerinin kümülatif analitiği (`GET /api/v1/analytics/organizer`) ve Admin platform geneli gösterge paneli (`GET /api/v1/analytics/dashboard`) uçlarının DB agregasyon sorguları ve testleriyle geliştirilmesi.
* [ ] **7.5 (Opsiyonel / Bonus) Multi-Stage Dockerfile & GitHub Actions CI:** Multi-stage `Dockerfile` ve `.github/workflows/ci.yml` otomatik derleme ve test pipeline'ının kurulması.