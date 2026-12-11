# Ticket Reservation Ecosystem (Backend)

> **Repository Scope:** This repository contains the **Backend** service of the Ticket Reservation Ecosystem.  
> **Frontend Repository:** `[Frontend Repository](https://github.com/eyyupcankat/ticket-reservation-frontend)`

---

## 1. Project Overview

**Ticket Reservation Ecosystem** is a high-concurrency, enterprise-grade backend built with **Java 25** and **Spring Boot 4.1.0** for event ticketing, dynamic pricing, distributed seat reservation, marketplace payment processing, and asynchronous order/refund fulfillment.

### Core Problems Solved
- **Flash-Sale Double-Booking & Lock Starvation:** Combines O(1) Redis hold fast-fail checks, short-lived Redisson distributed mutexes, a 10-minute seat hold lifecycle, a 3-phase purchase saga (keeping external HTTP payment calls outside database transactions and distributed locks), JPA `@Version` optimistic locking, and a PostgreSQL partial unique index (`uk_tickets_active_seat`).
- **Dual-Write Message Loss:** Eliminates PostgreSQL-to-Kafka inconsistencies via a priority-ordered **Transactional Outbox** (`outbox_events` + leader-only `OutboxPublisherService`) with exponential backoff and Dead Letter Topic (`.DLT`) isolation.
- **No-Wallet Marketplace Compliance & Payment Resilience:** Integrates directly with **Iyzico** behind a DIP abstraction (`PaymentClient` / `SubMerchantClient`) protected by programmatic **Resilience4j** Circuit Breaker & Retry policies, KVKK-compliant TCKN/VKN/IBAN masking, and penny-exact 10% platform / 90% organizer escrow split computation.
- **Domain Integrity & Fraud Safeguards:** Enforces venue scheduling overlap prevention (`409 Conflict`), community-driven fraud auto-suspension (threshold: 5 verified-buyer reports), RBAC + SpEL resource ownership guards, tiered Redisson rate limiting, and AOP-based request idempotency.

### Implementation Status & Roadmap
- **Implemented (Stages 1 – 6.5b):** Core DDD modules (`user`, `venue`, `event`, `seat`, `ticket`, `pricing`, `report`, `payment`, `notification`, `common`), Flyway `V1`–`V12`, JWT Access/Refresh + Redis token blacklist, State & Strategy patterns, Redisson locks/holds/cache/rate-limiting/idempotency, Iyzico DIP + Resilience4j + KYC onboarding, Transactional Outbox + Kafka + `.DLT`, 3-phase Purchase Saga, and Async Refund Choreography.
- **Planned Roadmap (Stages 6.6 – 7.5):** Automated Escrow Settlement Scheduler, Refund Surge Anomaly Detector, QR Image / PDF Ticket Rendering & Gate Validation endpoints, GraphQL Seatmap API, SMTP 2FA OTP Password Reset, Testcontainers / k6 Load Benchmarks, Actuator/Prometheus Observability, Analytics Dashboards, and Dockerfile / CI pipeline.

---

## 2. System Architecture

```mermaid
flowchart TD
    Client["Client / Frontend / API Consumer"] --> Security["Spring Security Filter Chain (JwtAuthenticationFilter + RateLimitFilter)"]
    Security --> AOP["AOP Layer (@Idempotent + Method Security @PreAuthorize)"]
    AOP --> Controllers["REST Controllers (9 Controllers / 43 Endpoints)"]

    subgraph Core["DDD Domain Modules"]
        AuthUser["user (Auth, RBAC, KYC Sub-Merchant)"]
        VenueEvent["venue, event, report (Schedules, Fraud Auto-Suspend)"]
        SeatLock["seat (Bulk Batch Gen, State, 10m Holds)"]
        Pricing["pricing (Standard, EarlyBird, DemandSurge)"]
        TicketSaga["ticket (OrderSagaOrchestrator, Outbox, Refund)"]
        Payment["payment (PaymentClient DIP + Resilience4j)"]
    end

    Controllers --> AuthUser
    Controllers --> VenueEvent
    Controllers --> SeatLock
    Controllers --> TicketSaga
    TicketSaga --> Pricing
    TicketSaga --> Payment

    subgraph Persistence["Polyglot Persistence & In-Memory Tier"]
        PG[("PostgreSQL 16 (ACID Core, JSONB, Flyway V1-V12, outbox_events)")]
        Mongo[("MongoDB 7 (venue_seat_maps Large JSON Layouts)")]
        Redis[("Redis 7 / Redisson (Locks, Holds, Idempotency, RateLimit, Blacklist, Cache)")]
    end

    AuthUser --> PG
    VenueEvent --> PG
    VenueEvent --> Mongo
    SeatLock --> PG
    TicketSaga --> PG
    VenueEvent --> Redis
    SeatLock --> Redis
    AOP --> Redis
    Security --> Redis

    Payment -->|"IYZWSv2 / Mock"| Gateway["External Iyzico Payment Gateway"]

    PG -->|"Polled every 3s (Leader Lock)"| Outbox["OutboxPublisherService"]
    Outbox -->|"acks=all, idempotence=true"| Kafka[["Apache Kafka (6 Topics + 6 .DLT)"]]
    Kafka -->|"ticket-refund-requested"| RefundConsumer["RefundEventConsumer"]
    Kafka -->|"ticket-purchased, ticket-refunded, alerts"| NotifConsumer["NotificationConsumerService"]
    Kafka -->|"Non-retryable / 3x Failed"| DLT["DeadLetterConsumerService (.DLT)"]
    RefundConsumer --> Payment
    RefundConsumer --> PG
    NotifConsumer --> Email["EmailSenderService (LoggingEmailSenderService)"]
```

---

## 3. Key Engineering Decisions

### 3.1 Multi-Layer Double-Booking Prevention & 3-Phase Purchase Saga
To eliminate both race conditions and database/lock starvation during payment gateway latency, `OrderSagaOrchestratorImpl` (intentionally non-`@Transactional`) coordinates with `TicketPurchaseTransactionDelegate`:
1. **O(1) Redis Fast-Fail (`hold:seat:{seatId}`):** Rejects requests immediately before acquiring a distributed mutex or DB connection if a seat is already held by another user.
2. **Distributed Mutex (`DistributedLockServiceImpl`):** Redisson `RLock` (`lock:seat:{seatId}`, `3000ms` wait, `5000ms` lease) serializes concurrent operations per seat.
3. **Strict Hold-Before-Purchase (`SeatLockServiceImpl`):** Seats must first be locked (`LOCKED` for 10 minutes via `POST /api/v1/seats/{id}/lock`). Expired holds are lazily detected (`Seat.isLockExpired()`) and swept by a leader-locked `SeatLockExpirationScheduler` in bounded batches (500 rows/batch, max 5 batches per minute).
4. **3-Phase Purchase Saga:**
   - **Phase 1 (Short Mutex + `REQUIRES_NEW` TX):** Validates ownership (IDOR check), `PUBLISHED` event state, organizer KYC `subMerchantKey`, and hold ownership; applies a **120-second payment grace window** if `< 2 minutes` remain on the hold; computes server-side dynamic price and 10%/90% split; persists a `PENDING` ticket (`saveAndFlush`).
   - **Phase 2 (No Lock, No DB TX):** Invokes `PaymentService.charge(...)` so network latency never holds DB connections or Redis locks. On gateway decline/error, cancels the `PENDING` ticket under a short mutex.
   - **Phase 3a (Short Mutex + `REQUIRES_NEW` TX):** Re-verifies hold ownership/expiry, generates a 256-bit `SecureRandom` `qr_code_hash`, marks the ticket `COMPLETED` (`payoutStatus = HELD`), transitions the seat `LOCKED -> SOLD`, writes a `TICKET_PURCHASED` row to `outbox_events`, and evicts the Redis hold key post-commit.
   - **Phase 3b (Automatic Compensation):** If Phase 3a DB finalization fails after a successful charge, triggers an automatic `PaymentService.refund(...)` outside locks/transactions; if compensation itself fails, persists a high-priority (`priority = 10`) `PAYMENT_COMPENSATION_FAILED` outbox event.
5. **Zombie Cleanup & Database Safety Nets:** `StalePendingTicketScheduler` sweeps `PENDING` tickets older than 15 minutes using **Keyset Pagination** (`id > :lastId`, `Limit.of(200)`). JPA `@Version` optimistic locking on `Seat` and PostgreSQL partial unique index `uk_tickets_active_seat` (`WHERE status IN ('PENDING', 'COMPLETED', 'USED', 'REFUND_PENDING') AND is_deleted = false`) guarantee single-active-ticket integrity at the storage layer.

### 3.2 Polyglot Persistence Rationale
| Store | Responsibility & Engineering Rationale |
| :--- | :--- |
| **PostgreSQL 16** | ACID core (`users`, `venues`, `events`, `seats`, `tickets`, `event_reports`, `outbox_events`) managed by Flyway (`V1`–`V12`) with `open-in-view: false` and `ddl-auto: validate`. Uses JSONB (`events.event_details`), JPA Auditing (`AuditorAwareImpl`), Hibernate 6 soft delete (`@SQLDelete` / `@SQLRestriction`), partial unique indexes (`uk_tickets_active_seat`, `uk_tickets_qr_code_hash`), and 1,000-row `JdbcTemplate.batchUpdate()` bulk seat generation (`SeatGenerationServiceImpl` with `reWriteBatchedInserts=true`). |
| **MongoDB 7** | Stores large, variable-structure venue seating blueprints (`MongoVenueSeatMap` in `venue_seat_maps` with RFC 4122 Standard UUID representation) capable of representing 50,000+ seat layouts without relational schema bloat or multi-table JOIN overhead. |
| **Redis 7 (Redisson)** | Powers 7 distinct coordination/caching mechanisms: (1) `lock:seat:{seatId}` & scheduler leader locks; (2) `hold:seat:{seatId}` (10m TTL); (3) `idempotency:{scope}:{method}:{uri}:{key}` (`SETNX` + SHA-256 body hash, 120s TTL); (4) `bucket:ratelimit:{tier}:{id}` (`RRateLimiter`: Tier 1 `120/60s`, Tier 2 `10/60s`, Tier 3 `5/10s`); (5) `blacklist:token:{jti}` & `blacklist:user:{email}:revoked_before`; (6) Cache-Aside `events` (5m TTL) & `venues` (10m TTL) with `setTransactionAware(true)` and Fail-Open DB fallback; (7) `kafka:processed:{group}:{outboxId}` 2-phase consumer idempotency (`PROCESSING` 60s -> `DONE` 24h, Fail-Secure retry). |

### 3.3 Transactional Outbox, Kafka Choreography & `.DLT`
- **Outbox Poller (`OutboxPublisherService`):** Runs every 3s under a Redisson leader lock, polling up to 100 `PENDING` events ordered by `priority DESC, created_at ASC` (preventing OTP/critical alerts from suffering Head-of-Line blocking). Executes Kafka I/O outside any DB transaction (`acks=all`, `enable.idempotence=true`, `X-Outbox-Event-Id` and `X-Event-Type` headers), applies exponential backoff (`5s, 15s, 45s, 120s, 300s`) up to 5 retries, and redacts sensitive payloads (`"[REDACTED]"`) after `SENT`.
- **Topics Provisioned (`KafkaConfig`):** `ticket-purchased`, `ticket-refund-requested`, `ticket-refunded`, `auth-otp-requested`, `refund-surge-alert`, `payment-compensation-failed` — each with a paired `<topic>.DLT`.
- **Retry, DLT & Choreography:** `DefaultErrorHandler` performs 3 total attempts (`1000ms` backoff, 2 retries) before `DeadLetterPublishingRecoverer` routes failures to `.DLT` (non-retryable serialization/validation errors go straight to `.DLT`). `DeadLetterConsumerService` uses a dedicated `dltKafkaListenerContainerFactory` with zero retries to prevent `.DLT.DLT` loops. `RefundEventConsumer` processes `ticket-refund-requested` asynchronously outside DB transactions: treats gateway "already refunded" responses idempotently, retries transient 5xx (`PaymentGatewayException`), marks permanent 4xx (`PaymentRejectedException`) as `REFUND_FAILED`, releases the seat (`SoldSeatState.releaseForRefund`: `SOLD -> AVAILABLE`), and publishes `TICKET_REFUNDED`.

### 3.4 Payment Abstraction, Resilience4j & KVKK KYC
- **DIP Gateway Switching:** `PaymentClient` and `SubMerchantClient` switch cleanly between `IyzicoPaymentClient` / `IyzicoSubMerchantClient` (`iyzico.mode=live`, `IYZWSv2` HMAC-SHA256 signing, fail-fast `IyzicoProperties`) and `MockPaymentClient` / `MockSubMerchantClient` (`iyzico.mode=mock`).
- **Programmatic Resilience4j (`ResilienceConfig`):** Separate registries for `iyzicoPayment` and `iyzicoSubMerchant` composing `Retry(CircuitBreaker(call))` (sliding window: 10 calls, min 5, 50% threshold, 30s open wait, 3 half-open calls; 3 retry attempts at `200ms`). `PaymentRejectedException` (4xx) is ignored by both CB and Retry; `PaymentGatewayException` (5xx/timeout) triggers both.
- **KVKK-Safe KYC Onboarding:** `SubMerchantOnboardingValidator` enforces Turkish IBAN Mod-97 checksums and TCKN/VKN rules; `SensitiveDataMasker` ensures raw identity numbers and IBANs are never persisted or logged (only masked summaries and `subMerchantKey`).

### 3.5 Domain Design Patterns, Scheduling & Fraud Protection
- **State Pattern:** `EventState` (`DRAFT`, `PUBLISHED`, `SUSPENDED`, `CANCELLED`, `COMPLETED`) and `SeatState` (`AVAILABLE`, `LOCKED`, `SOLD`, `BLOCKED`) enforce valid lifecycle transitions via `@PostLoad` state factories.
- **Strategy Pattern (`PricingServiceImpl`):** Server-side pricing auto-selects `DemandSurgePricingStrategy` (+25% when occupancy `> 80%`) > `EarlyBirdPricingStrategy` (-20% when `> 30` days ahead) > `StandardPricingStrategy` (base price).
- **Venue Scheduling Conflict Engine:** `EventRepository.existsConflictingEvents` checks time-interval overlap (`date < newEndDate AND end_date > newStartDate`) on creation and updates (`409 VENUE_ALREADY_BOOKED`).
- **Community Fraud Auto-Suspension:** `EventReportServiceImpl` enforces one report per `(event_id, reporter_id)`. Once an event accumulates `>= 5` pending reports from **verified ticket buyers** (`isVerifiedBuyer = true`, anti-Sybil defense), it automatically transitions to `SUSPENDED` and evicts the event cache.

### 3.6 Security, Centralized Exception Handling & Strict Validation
- **Auth & RBAC:** Stateless HMAC-SHA256 JWT (15m Access / 24h Refresh), `BCryptPasswordEncoder(12)`, Redis token blacklist (single-device `jti` + global `revoked_before`), `@EnableMethodSecurity` with SpEL `SecurityService` ownership guards (`isAccountOwner`, `isVenueOwner`, `isEventOrganizer`, `isTicketOwner`, `isSeatEventOrganizer`, `isSeatLockOwner`), CORS allowlist, and strict security headers (`CSP`, `HSTS`, `X-Frame-Options: DENY`, `Referrer-Policy`, `Permissions-Policy`). Redis outages fail closed (`503 SERVICE_UNAVAILABLE`) on security, locking, idempotency, and rate-limiting paths.
- **Unified Payloads & Validation:** `GlobalResponseHandler` wraps responses in `ControllerResponse<T>` / `PageResponse<T>`. `GlobalExceptionHandler` normalizes `BaseException`, Jakarta Bean Validation errors, DB constraint violations, optimistic locks (`409`), and security exceptions into `ApiError<T>`.

---

## 4. Tech Stack

| Category | Technology | Version / Details |
| :--- | :--- | :--- |
| **Language & Framework** | Java, Spring Boot | Java 25, Spring Boot 4.1.0 |
| **Web, AOP & Validation** | Spring WebMVC, Spring AOP, Jakarta Validation | Declarative `@Idempotent` aspect, DTO Bean Validation |
| **Persistence & Migrations** | Spring Data JPA, Hibernate, Flyway, Spring Data MongoDB | PostgreSQL 16 (`V1`–`V12`), MongoDB 7, `JdbcTemplate` batching |
| **Caching & Concurrency** | Redis, Redisson | Redis 7, Redisson `3.44.0` (`RLock`, `RBucket`, `RRateLimiter`, Cache) |
| **Messaging** | Apache Kafka, Spring Kafka | Confluent Kafka `7.5.0`, Transactional Outbox, `.DLT` recovery |
| **Security** | Spring Security, JJWT, BCrypt | JJWT `0.12.6` (HS256), RBAC + SpEL, Security Headers |
| **Resilience & Mapping** | Resilience4j, MapStruct, Lombok | Resilience4j `2.3.0`, MapStruct `1.6.3` |
| **API Docs & Testing** | SpringDoc OpenAPI, JUnit 5, Mockito, WireMock | SpringDoc `3.2.0` (`/swagger-ui.html`), WireMock `3.12.1` |
| **Containerization** | Docker & Docker Compose | PostgreSQL, MongoDB, Redis, Zookeeper, Kafka |

---

## 5. Getting Started (Local Setup)

### Prerequisites
- **Java 25** (JDK 25)
- **Docker & Docker Compose**
- **OpenSSL** (for generating a cryptographic JWT secret)

### 1. Clone the Repository
```bash
git clone https://github.com/<your-username>/ticket-reservation-ecosystem.git
cd ticket-reservation-ecosystem
```

### 2. Configure Environment Variables
Copy the template and customize credentials locally (Spring Boot imports `.env` automatically via `spring.config.import=optional:file:.env[.properties]`):
```bash
cp .env.example .env
```
Generate a secure 256-bit+ Base64 JWT secret and paste it into `JWT_SECRET_KEY` in `.env`:
```bash
openssl rand -base64 32
```
Make sure `POSTGRES_PASSWORD`, `MONGO_PASSWORD`, `MONGO_URI`, and `JWT_SECRET_KEY` are populated in `.env`. On the `dev` profile, `DataInitializer` seeds demo accounts only if `DEV_SEED_ADMIN_PASSWORD` and `DEV_SEED_ORGANIZER_PASSWORD` are set in `.env`.

### 3. Start Infrastructure Containers
```bash
docker compose up -d
docker compose ps
```
This starts **PostgreSQL** (`5432`), **MongoDB** (`27017`), **Redis** (`6379`), **Zookeeper** (`2181`), and **Apache Kafka** (`9092`).

### 4. Run the Application
```bash
./mvnw spring-boot:run
```
- **API Base URL:** `http://localhost:8080`
- **Swagger UI:** `http://localhost:8080/swagger-ui.html`
- **OpenAPI JSON:** `http://localhost:8080/v3/api-docs`

### 5. Run the Test Suite
Create the `ticketdb_test` database once inside the PostgreSQL container, then run Maven tests (`test` profile is activated automatically by `maven-surefire-plugin`):
```bash
docker exec -it ticket_postgres psql -U postgres -c "CREATE DATABASE ticketdb_test;"
./mvnw test
```

---

## 6. API Overview

All responses follow the `ControllerResponse<T>` envelope (or `PageResponse<T>` for paginated queries), and errors return `ApiError<T>`.

### Auth & Users (`/api/v1/auth`, `/api/v1/users`)
| Method | Endpoint | Access / Role | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/auth/register` | Public | Register account and issue Access & Refresh JWTs |
| `POST` | `/api/v1/auth/login` | Public | Authenticate credentials and issue Access & Refresh JWTs |
| `POST` | `/api/v1/auth/refresh` | Public | Exchange valid Refresh Token for a new Access Token |
| `GET` | `/api/v1/auth/me` | Authenticated | Get currently authenticated user profile |
| `POST` | `/api/v1/auth/logout` | Authenticated | Single-device logout (blacklist Access & Refresh `jti`s) |
| `POST` | `/api/v1/auth/logout-all` | Authenticated | Global logout across all devices (`revoked_before` timestamp) |
| `POST` | `/api/v1/users` | `ADMIN` | Create a user account |
| `GET` | `/api/v1/users` | `ADMIN` | List users (paginated) or lookup by `?email=` |
| `GET` | `/api/v1/users/{id}` | `ADMIN` or Account Owner | Retrieve user profile by ID |
| `PUT` | `/api/v1/users/{id}` | `ADMIN` or Account Owner | Update user profile details |
| `DELETE` | `/api/v1/users/{id}` | `ADMIN` or Account Owner | Soft-delete user account |
| `PATCH` | `/api/v1/users/{id}/verify` | `ADMIN` | Verify organizer/user account |
| `PATCH` | `/api/v1/users/{id}/role` | `ADMIN` | Update user role |
| `PATCH` | `/api/v1/users/{id}/suspend` | `ADMIN` | Suspend or unsuspend user (`?suspended=true`) |
| `POST` | `/api/v1/users/sub-merchant` | `ORGANIZER` | KYC sub-merchant onboarding with KVKK masking |

### Venues & Seat Maps (`/api/v1/venues`)
| Method | Endpoint | Access / Role | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/venues` | `ORGANIZER`, `ADMIN` | Create venue (enforces city + address uniqueness) |
| `GET` | `/api/v1/venues` | Public | Search venues with pagination (`?name=&city=`) |
| `GET` | `/api/v1/venues/{id}` | Public | Get venue details (Redis Cache-Aside, 10m TTL) |
| `PUT` | `/api/v1/venues/{id}` | `ADMIN` or Venue Owner | Update venue details and evict cache |
| `DELETE` | `/api/v1/venues/{id}` | `ADMIN` or Venue Owner | Soft-delete venue and evict cache |
| `PUT` | `/api/v1/venues/{id}/seat-map` | `ADMIN` or Venue Owner | Upsert venue JSON seat map in MongoDB |
| `GET` | `/api/v1/venues/{id}/seat-map` | Public | Retrieve venue seat map document from MongoDB |
| `DELETE` | `/api/v1/venues/{id}/seat-map` | `ADMIN` or Venue Owner | Delete venue seat map document from MongoDB |

### Events & Fraud Reports (`/api/v1/events`)
| Method | Endpoint | Access / Role | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/events` | `ORGANIZER`, `ADMIN` | Create event (enforces venue scheduling overlap check) |
| `GET` | `/api/v1/events` | Public | Dynamic Criteria API paginated event search |
| `GET` | `/api/v1/events/{id}` | Public | Get event details (Redis Cache-Aside, 5m TTL) |
| `PUT` | `/api/v1/events/{id}` | `ADMIN` or Event Organizer | Update event details (re-validates venue schedule) |
| `DELETE` | `/api/v1/events/{id}` | `ADMIN` or Event Organizer | Soft-delete event and evict cache |
| `PATCH` | `/api/v1/events/{id}/status` | `ADMIN` or Event Organizer | Transition status via State Pattern (`SUSPENDED -> PUBLISHED` Admin-only) |
| `PATCH` | `/api/v1/events/{id}/verify` | `ADMIN` | Mark event as Admin-verified |
| `POST` | `/api/v1/events/{id}/reports` | `USER`, `ADMIN` | Report fraud/abuse (auto-suspends at 5 verified-buyer reports) |
| `GET` | `/api/v1/events/{id}/reports` | `ADMIN` or Event Organizer | List event reports (reporter identity masked for organizers) |

### Seats & Seat Locking (`/api/v1/seats`)
| Method | Endpoint | Access / Role | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/seats/bulk` | `ADMIN` or Event Organizer | Bulk-generate seats via `JdbcTemplate.batchUpdate` (1,000-row chunks) |
| `GET` | `/api/v1/seats` | Public | Paginated seat list (`?eventId=&status=`) |
| `GET` | `/api/v1/seats/{id}` | Public | Get seat details by ID |
| `GET` | `/api/v1/seats/available-count` | Public | Count `AVAILABLE` seats for `?eventId=` |
| `PATCH` | `/api/v1/seats/{id}/status` | `ADMIN` or Event Organizer | Transition seat status (`BLOCKED`/`AVAILABLE`) via State Pattern |
| `POST` | `/api/v1/seats/{id}/lock` | Authenticated | Acquire 10-minute seat hold lock (Redis fast-fail + mutex) |
| `POST` | `/api/v1/seats/{id}/unlock` | `ADMIN` or Lock Owner | Release held seat back to `AVAILABLE` |

### Tickets & Async Refunds (`/api/v1/tickets`)
| Method | Endpoint | Access / Role | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/v1/tickets` | `USER`, `ADMIN` (`@Idempotent`) | Purchase held seat via 3-phase Saga (`Idempotency-Key` header required) |
| `GET` | `/api/v1/tickets` | Authenticated | Paginated ticket search via `TicketSpecification` (IDOR-scoped) |
| `GET` | `/api/v1/tickets/{id}` | `ADMIN` or Ticket Owner | Get ticket details by ID |
| `POST` | `/api/v1/tickets/{id}/refund` | `ADMIN` or Ticket Owner (`@Idempotent`) | Request async refund (`202 Accepted`, Outbox -> Kafka choreography) |

---

## 7. Screenshots

Drop showcase screenshots into `docs/screenshots/` before pushing to GitHub:

### Swagger UI & REST Endpoints
![Swagger UI](docs/screenshots/swagger-ui.png)

### MongoDB Venue Seat Map Layout
![Seatmap UI / JSON](docs/screenshots/seatmap.png)

### High-Concurrency Saga & Kafka Outbox Flow
![Kafka Outbox Flow](docs/screenshots/kafka-outbox-flow.png)

### Docker Infrastructure Stack
![Docker Compose Stack](docs/screenshots/docker-stack.png)
