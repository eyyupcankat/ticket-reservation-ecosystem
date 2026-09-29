# 🚀 High-Concurrency Ticket Reservation Ecosystem - Master Blueprint

## 1. Proje Paket Yapısı (DDD / Bounded Context Approach)

com.eyyupcankat.ticketreservation
├── common
│   ├── entity (BaseEntity, Auditable)
│   ├── exception (GlobalExceptionHandler, ApiError, BusinessException)
│   └── config (SwaggerConfig, JacksonConfig, SecurityConfig, RedisConfig, KafkaConfig)
├── user
│   ├── entity (User)
│   ├── enums (Role)
│   ├── repository (UserRepository)
│   ├── dto (UserRequestDto, UserResponseDto)
│   ├── mapper (UserMapper)
│   ├── service (UserService, UserServiceImpl)
│   └── controller (UserController)
├── venue
│   ├── entity (Venue, MongoVenueSeatMap)
│   ├── repository (VenueRepository, MongoVenueMapRepository)
│   ├── dto (VenueDto)
│   ├── mapper (VenueMapper)
│   ├── service (VenueService)
│   └── controller (VenueController)
├── event
│   ├── entity (Event)
│   ├── enums (EventStatus, EventType)
│   ├── repository (EventRepository)
│   ├── dto (EventCreateRequestDto, EventResponseDto)
│   ├── mapper (EventMapper)
│   ├── service (EventService)
│   └── controller (EventController)
├── seat
│   ├── entity (Seat)
│   ├── enums (SeatStatus)
│   ├── state (SeatState, AvailableSeatState, LockedSeatState, SoldSeatState)
│   ├── repository (SeatRepository)
│   ├── dto (SeatResponseDto)
│   ├── mapper (SeatMapper)
│   ├── service (SeatService)
│   └── controller (SeatController)
├── ticket
│   ├── entity (Ticket)
│   ├── enums (TicketStatus)
│   ├── repository (TicketRepository)
│   ├── dto (TicketPurchaseRequestDto, TicketResponseDto, RefundRequestDto)
│   ├── mapper (TicketMapper)
│   ├── service (TicketService, OrderSagaOrchestrator)
│   └── controller (TicketController)
├── pricing
│   └── strategy (PricingStrategy, StandardPricingStrategy, EarlyBirdPricingStrategy, DemandSurgePricingStrategy)
├── payment
│   ├── client (IyzicoPaymentClient)
│   └── service (PaymentService)
└── notification
    └── kafka (KafkaEventProducerService, NotificationConsumerService)


---

## 2. Veritabanı Mimarisi (ERD & Polyglot Persistence)

### A. RDBMS (PostgreSQL) - İlişkisel Şema

**USERS Tablosu**
| Kolon | Veri Tipi | Açıklama / Kısıtlama |
| :--- | :--- | :--- |
| `id` | UUID | Primary Key |
| `email` | VARCHAR(255) | Unique, Not Null |
| `password` | VARCHAR(255) | Hashed |
| `role` | ENUM | USER, ORGANIZER, ADMIN |
| `is_verified` | BOOLEAN | Organizatör onay durumu |

**VENUES Tablosu**
| Kolon | Veri Tipi | Açıklama / Kısıtlama |
| :--- | :--- | :--- |
| `id` | UUID | Primary Key |
| `name` | VARCHAR(255) | Sabit mekan adı (Örn: Zorlu PSM) |
| `city` | VARCHAR(100) | Şehir |
| `address` | TEXT | Açık adres |

**EVENTS Tablosu**
| Kolon | Veri Tipi | Açıklama / Kısıtlama |
| :--- | :--- | :--- |
| `id` | UUID | Primary Key |
| `organizer_id` | UUID (FK) | -> users.id |
| `venue_id` | UUID (FK) | -> venues.id (Nullable - Sabit mekan için) |
| `venue_name` | VARCHAR(255) | Ad-hoc mekan adı (venue_id null ise) |
| `venue_address` | TEXT | Ad-hoc mekan adresi (venue_id null ise) |
| `name` | VARCHAR(255) | Etkinlik adı |
| `date` | TIMESTAMP | Etkinlik tarihi |
| `event_type` | JSONB | Dinamik detaylar (Sanatçı, Takımlar vb.) |
| `is_verified` | BOOLEAN | Admin onaylı etkinlik rozeti |
| `status` | ENUM | DRAFT, PUBLISHED, CANCELLED |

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
| `seat_id` | UUID (FK) | -> seats.id (Unique) |
| `event_id` | UUID (FK) | -> events.id |
| `purchase_price` | DECIMAL | Satın alınan anki kesin fiyat |
| `qr_code_hash` | VARCHAR(255) | Kapı doğrulaması için benzersiz hash |
| `payment_trans_id` | VARCHAR(255) | İyzico'dan dönen dekont/işlem id |
| `status` | ENUM | PENDING, COMPLETED, REFUND_PENDING, REFUNDED, REFUND_FAILED |

### B. NoSQL (MongoDB)
- **`venue_seat_maps` Collection:** 50.000 koltuklu devasa salon krokileri (`_id`, `venue_id`, `layout_json`).

### C. In-Memory Store (Redis)
- **Distributed Lock Key:** `lock:seat:{seat_id}` (Redisson ile aynı koltuğa eşzamanlı 10.000 isteği engelleme).
- **Hold Lock Key:** `hold:seat:{seat_id}` (TTL: 600 sn - Ödeme ekranındaki 10 dakikalık geçici kilit).

---

## 🎒 CEBİMİZE KOYDUKLARIMIZ (Taviz Verilmeyecek Mimari Kurallar)
*Eğer aşağıdaki konular atlanarak doğrudan standart kod yazımına geçilirse, geliştirme durdurulacak ve bu listeye dönülecektir.*

- [ ] **Test-Driven Development (TDD) Zorunluluğu:** Testler koddan sonra yazılmayacak. Servis iş kuralları ve Controller uçları yazılmadan önce, özellikle "Aynı koltuğa çift tıklama" gibi kritik senaryoların Unit ve Integration testleri önceden yazılıp kırmızıdan yeşile (Red-Green) geçirilecek.
- [ ] **Özelleştirilmiş Hata Yönetimi (Exception Handler) Çatışması:** Custom yazdığımız error metotlarının yapısıyla, standart ApiError response objeleri arasındaki o yapısal çakışma (conflict) es geçilmeyecek. Veritabanı constraint hataları dahil tüm exception'lar tek bir global standartta istemciye dönülecek.
- [ ] **Race Condition / Optimistic Locking:** `seats` tablosundaki `@Version` anotasyonu süs olarak kalmayacak. Aynı anda iki kişinin aynı koltuğu almaya çalıştığı senaryo (OptimisticLockException) bilinçli olarak tetiklenip, servis katmanında yakalanacak.
- [ ] **DDD İzolasyonu ve Mikroservis Vizyonu:** Klasörler (ticketing, payment vs.) birbirinin içine girmeyecek. Sistem, ileride "bu projeyi monolith'ten mikroservislere bölüyoruz" denildiğinde en az acı verecek şekilde, sınırları (Bounded Context) kesin çizilmiş olarak kodlanacak.
- [ ] **Doğrudan Dış Ödeme (İyzico) Akışı:** Cüzdan (Wallet) yapısı kullanılmayacak. Biletin satılması işlemi doğrudan 3. parti ödeme servisinin HTTP cevaplarına bağlanacak ve dönen dekont numarası (`payment_transaction_id`) veritabanına işlenecek.
- [ ] **10 Dakika Kilit Kuralı:** Kullanıcı ödeme sayfasına gittiğinde koltuk `LOCKED` statüsüne geçecek. Bu kilitleri 10 dakika sonra geri açacak asenkron mekanizma (İlk etapta `@Scheduled`, sonrasında apache kafka) kesinlikle kurgulanacak.
- [ ] **Asenkron İade (Refund) Süreci:** İade butonuna basıldığında bilet sadece statü değiştirmeyecek (`REFUND_PENDING`). Arka planda ödeme servisiyle konuşup sonucu statüye yansıtacak asenkron akış tasarlanacak.
- [ ] **JSONB Kullanımı:** PostgreSQL'deki `event_type` sütunu için klasik kolonlar açmak yerine JSONB kullanılarak dinamik veri (konser sanatçısı vs. maç takımları) tutma pratiği yapılacak.
- [ ] **Rol Bazlı Erişim (RBAC) ve Onay Mekanizması:** Güvenlik sadece login olmakla sınırlı kalmayacak. `is_verified` bayrağı kullanılarak onaylı olmayan organizatörlerin etkinliklerinin listelenmemesi ve sadece Admin yetkisinin onay verebilmesi kodlanacak.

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
* [ ] **2.1 Ortak Hata ve Yanıt Altyapısı (ve Testleri):** `MessageType`, `BaseException`, `ApiError`, `GlobalExceptionHandler`, `GlobalResponseHandler` sınıflarının kurulması ve MockMvc/Unit testlerinin yazılması.
* [ ] **2.2 DTO, Validation ve MapStruct (ve Mapper Testleri):** Request/Response DTO'larının Jakarta validation ile yazılması, MapStruct mapper'larının tanımlanması ve test edilmesi.
* [ ] **2.3 Repository Katmanı (ve DataJpa Testleri):** Spring Data JPA arayüzlerinin ve özel sorguların (JPQL/Derived) tanımlanıp test edilmesi.
* [ ] **2.4 Servis Katmanı ve TDD (Unit Tests):** Servis iş mantıklarının kurulması ve JUnit 5 + Mockito unit testlerinin yazılması.
* [ ] **2.5 REST Controller Katmanı (ve MockMvc Testleri):** Temiz uç noktaların (`User`, `Event`, `Seat`, `Ticket`) tanımlanıp MockMvc ile test edilmesi.
* [ ] **2.6 Swagger / OpenAPI Dokümantasyonu:** SpringDoc OpenAPI entegrasyonu ile API uçlarının belgelenmesi.

### 🎯 AŞAMA 3: Güvenlik ve Rol Yönetimi (Security & RBAC)
* [ ] **3.1 Spring Security & JWT (ve Auth Testleri):** `SecurityConfig`, `JwtAuthenticationFilter`, `JwtTokenProvider` kurulumu ve token generation/validation/filter birim testlerinin yazılması.
* [ ] **3.2 Rol Bazlı Erişim (RBAC ve 403 Testleri):** `USER`, `ORGANIZER`, `ADMIN` rolleri ve `@PreAuthorize` anotasyonlarının eklenip `@WithMockUser` ile 401/403 yetki testlerinin yazılması.
* [ ] **3.3 Doğrulama (Verify) Akışları (ve İş Kuralı Testleri):** Admin'in organizatör ve etkinlik onaylama (`is_verified`) mantığının kodlanıp onaylı/onaysız filtreleme testlerinin yapılması.

### 🎯 AŞAMA 4: Tasarım Kalıpları (Design Patterns) ve JSONB
* [ ] **4.1 State Pattern (ve Durum Geçiş Testleri):** Koltuk durum geçişlerinin (`AVAILABLE`, `LOCKED`, `SOLD`) State kalıbı ile kurgulanıp geçersiz geçiş (IllegalState) testlerinin yazılması.
* [ ] **4.2 Strategy Pattern (ve Dinamik Fiyatlandırma Testleri):** `PricingStrategy` interface'i ile `Standard`, `EarlyBird` ve `DemandSurge` algoritmalarının yazılıp formül doğrulama testlerinin yapılması.
* [ ] **4.3 JSONB Entegrasyonu (ve Persistence Testleri):** PostgreSQL `event_type` sütunu için Jackson mapping konfigürasyonlarının yapılıp `@DataJpaTest` ile test edilmesi.

### 🎯 AŞAMA 5: Yüksek Eşzamanlılık (High Concurrency) ve Redis Distributed Lock
* [ ] **5.1 Redisson Entegrasyonu (ve Kilit Testleri):** `RedissonClient` konfigürasyonu, `DistributedLockService` yazılması ve kilit alma/bırakma testlerinin yapılması.
* [ ] **5.2 Redis TTL & Kilit Mekanizması (ve Asenkron Kilit Açma Testleri):** Ödeme ekranındaki 10 dakikalık `LOCKED` durumu ve TTL süresi bitince otomatik kilit açma mantığının test edilmesi.
* [ ] **5.3 Optimistic Locking (ve Race Condition Testleri):** `@Version` ile aynı koltuğa eşzamanlı çift istek simülasyonu ve `OptimisticLockException` testlerinin yazılması.

### 🎯 AŞAMA 6: Dağıtık Sistemler (Kafka, Saga & Resilience4j)
* [ ] **6.1 İyzico Ödeme & Resilience4j (ve Fallback Testleri):** Dış ödeme çağrılarına `CircuitBreaker` ve `Retry` eklenmesi; MockWebServer/WireMock ile ağ kesintisi ve fallback testlerinin yapılması.
* [ ] **6.2 Saga Orchestrator (ve Telafi/Rollback Testleri):** Koltuk kilitleme $\rightarrow$ Ödeme $\rightarrow$ Bilet akışının ve hata durumundaki kompanzasyon (Rollback) adımlarının test edilmesi.
* [ ] **6.3 Kafka Pipeline (ve EmbeddedKafka Testleri):** `TicketPurchasedEvent` asenkron PDF ve bildirim akışının `EmbeddedKafka` ile entegrasyon testlerinin yazılması.
* [ ] **6.4 GraphQL Katmanı (ve Query Testleri):** Salon krokisi için GraphQL şeması ve resolver uçlarının yazılıp test edilmesi.

### 🎯 AŞAMA 7: Testler ve Gözlemlenebilirlik (Testing & Observability)
* [ ] **7.1 Uçtan Uca Entegrasyon Testleri (Testcontainers):** Gerçek Docker konteynerleri (PostgreSQL, Redis, Kafka) üzerinde 10.000 eşzamanlı istek kilit ve sipariş testlerinin yazılması.
* [ ] **7.2 Actuator & Prometheus Metrik Doğrulaması:** Performans metriklerinin ve sağlık uçlarının (`/actuator/health`, `/actuator/prometheus`) doğrulanması.