# Aşama 6: Dağıtık Sistemler, Ödeme, Escrow, Outbox, Kafka, Saga, QR/PDF ve GraphQL (Distributed Systems, Payments, Saga, Event-Driven & GraphQL)

## 1. Amaç ve Kapsam
Bu aşamada:
1. **İyzico Ödeme İstemcisi & Resilience4j (No-Wallet Politikası & Fail-Secure Fallback):** Sistemde asla yerel cüzdan (`Wallet`) veya bakiye tutulmaz. Tüm bilet ödemeleri ve iadeleri `PaymentClient` arayüzü (DIP) arkasında soyutlanan `IyzicoPaymentClient` üzerinden dış ödeme geçidine bağlanır. Ağ kesintileri ve geçici 5xx hatalarına karşı Resilience4j `@CircuitBreaker` ve `@Retry` uygulanır; 4xx istemci hataları (`ignoreExceptions`) retry'a sokulmaz, kesinti halinde ise fail-secure `503 Service Unavailable` (`PAYMENT_GATEWAY_UNAVAILABLE`) fallback yanıtı üretilir. Tüm API anahtarları yalnızca `.env` / environment variable üzerinden alınır.
2. **Sıfır-İnsan Otomatik KYC (Iyzico Sub-Merchant Onboarding):** Organizatörlerin pazar yeri alt üye işyeri olarak doğrulanması (`POST /api/v1/users/sub-merchant`) için Flyway **V10** göçüyle (`V10__add_sub_merchant_and_escrow_fields.sql` — *Not: Aşama 5 V9 ile kapandığı için Aşama 6 şema göçleri V10'dan devam eder*) `users` tablosuna `tckn`, `vkn`, `iban`, `sub_merchant_key`, `sub_merchant_type`, `is_payout_frozen` kolonları; `tickets` tablosuna ise `payment_item_trans_id`, `payout_status`, `escrow_approved_at`, `used_at` kolonları eklenir. Başarılı onboarding sonrası `user.isVerified = true` yapılır, KVKK gereği yanıt DTO'larında hassas alanlar maskelenir ve geçersiz bilgiler fail-secure reddedilir.
3. **Otomatik Escrow Hakediş Motoru (Automated Payout Scheduler):** Etkinlik bitiş tarihinin (`end_date`) üzerinden 48 saatlik itiraz penceresi geçmiş, üzerinde açık fraud raporu bulunmayan ve hesabı dondurulmamış (`!isSuspended && !isPayoutFrozen`) organizatörlerin `PayoutStatus.HELD` durumundaki biletleri için `EscrowSettlementScheduler` çalışır. Stage 5.7'deki leader-only `DistributedLockService` koruması ve `Pageable` batch ile Iyzico `approvePaymentTransaction` tetiklenir; %10 platform komisyonu (`RoundingMode.HALF_UP`) düşülerek hakediş serbest bırakılır.
4. **İade Dalgası (Refund Surge) & Anomali Tespit Motoru:** `RefundAnomalyDetectorScheduler` periyodik olarak son penceredeki iade oranlarını tarar. Yanlış pozitifleri önlemek için minimum satış hacmi eşiğini (örn. $\ge 10$ satılmış bilet) sağlayan ve %20+ iade oranına ulaşan etkinlikler tespit edildiğinde; organizatörün `isPayoutFrozen = true` yapılır, bekleyen ödemeler `PayoutStatus.FROZEN` statüsüne çekilir, `EventService` üzerinden DDD uyumlu biçimde etkinlik `SUSPENDED` statüsüne alınıp Redis önbelleği temizlenir, yeni etkinlik açma yetkisi kilitlenir (`403 Forbidden`) ve Outbox üzerinden `RefundSurgeAlertEvent` ile admin alarmı üretilir.
5. **Saga Orchestrator (`OrderSagaOrchestrator`):** Dış HTTP ödeme çağrısı boyunca PostgreSQL connection pool'unun kilitlenmesini (connection starvation) önlemek için 3 fazlı orkestrasyon uygulanır:
   - *Faz 1 (Reserve - Kısa DB Transaction):* Redisson mutex (`lock:seat:{seatId}`) alınır, Stage 5.3 kuralları (Hold-Before-Purchase, Lazy Expiration, IDOR, `@Version`) doğrulanır ve `TicketStatus.PENDING` kaydı oluşturulur.
   - *Faz 2 (External Payment - Transaction Dışı):* `PaymentService.charge(...)` ile Iyzico çağrısı yapılır.
   - *Faz 3 (Finalize veya Compensate - Kısa DB Transaction):* Ödeme başarılıysa bilet `COMPLETED`, koltuk `LOCKED -> SOLD` yapılır, `OutboxEvent` atomik kaydedilir ve post-commit `hold:seat:{seatId}` silinir. Ödeme başarısızsa bilet `CANCELLED` yapılır. Ödeme başarılı olup DB finalize aşaması çökerse otomatik kompanzasyon (`PaymentService.refund`) tetiklenir. İade akışı (`POST /api/v1/tickets/{id}/refund`) ise `REFUND_PENDING` + asenkron telafi/kesinleştirme ile yürütülür.
6. **Transactional Outbox Pattern & Poller (Dual-Write Güvenliği):** DB commit edilip Kafka'nın erişilemez olduğu senaryolarda olay kaybını sıfırlamak için `Ticket` / `Refund` / `Alert` mutasyonlarıyla aynı DB transaction'ında `OutboxEvent` kaydedilir. Flyway **V11** (`V11__enhance_outbox_events_for_poller.sql`) ile `retry_count`, `last_error`, `processed_at` kolonları eklenir. `OutboxPublisherService` leader-only dağıtık kilit altında `Pageable` batch ile `PENDING` kayıtları okuyup `acks=all` + `enable.idempotence=true` ayarlı Kafka'ya `aggregateId` partition key'i ile gönderir ve maksimum deneme sonrası kalıcı hataları `FAILED` işaretler.
7. **Kafka Consumer, Retry & Dead Letter Queue (DLQ / DLT):** `DefaultErrorHandler` + `DeadLetterPublishingRecoverer` ile geçici hatalar 3 kez yeniden denenir; serileştirme/şema gibi kurtarılamaz istisnalar (`JsonProcessingException`, `IllegalArgumentException`) doğrudan `.DLT` (örn. `ticket-purchased.DLT`) konusuna yönlendirilir. `NotificationConsumerService` idempotent tüketim sağlar, `DeadLetterConsumerService` ise DLT kayıtlarını alarm/inceleme için işler.
8. **QR Kod, PDF Bilet Üretim Motoru & Turnike Giriş Kontrolü:** ZXing ile benzersiz kriptografik `qr_code_hash` ve PNG QR kod üretilir; OpenPDF ile etkinlik, koltuk ve QR kodu içeren PDF bilet oluşturulur. `GET /api/v1/tickets/{id}/pdf` ucu için `GlobalResponseHandler`'ın `byte[]` yanıtlarını `ControllerResponse` içine sarmaması güvence altına alınır. `POST /api/v1/tickets/validate-qr` ucu ile turnikede atomik `COMPLETED -> USED` geçişi sağlanarak çift giriş (`TICKET_ALREADY_USED` - 409) engellenir.
9. **GraphQL Katmanı (Salon Krokisi & Esnek Sorgulama):** 50.000 koltuklu MongoDB salon krokilerinde (`MongoVenueSeatMap`) over-fetching'i önlemek amacıyla `spring-boot-starter-graphql` ile `schema.graphqls` ve `VenueSeatMapGraphQLResolver` kurulur. `/graphql` ucu `SecurityConfig` ile korunur, GraphiQL yalnızca `dev` profilinde açılır ve `GraphQlExceptionResolver` ile fail-secure hata uzantıları üretilir.
10. **Asenkron E-posta Bildirimleri ve 2FA Korumalı Şifre Yönetimi:** `EmailSenderService` (DIP) ile SMTP üzerinden bildirim ve OTP gönderimi Kafka consumer'larına bağlanır. Redis'te SHA-256 hash'lenmiş 6 haneli `SecureRandom` OTP (5 dk TTL, maksimum 5 deneme hakkı) ile `change-password`, user-enumeration korumalı `forgot-password` ve `reset-password` akışları yazılır. Başarılı şifre değişikliği/sıfırlaması sonrası Stage 5.6 `TokenBlacklistService.revokeAllUserTokens(email)` tetiklenerek tüm aktif oturumlar anında sonlandırılır ve uçlar `RateLimitFilter` Tier 3 kapsamına alınır.
11. **Katı TDD ve Definition of Done:** WireMock, `@EmbeddedKafka`, `@GraphQlTest`, `@WebMvcTest`, `@DataJpaTest` ve JUnit 5 + Mockito birim testleri eksiksiz yazılacak; `./mvnw clean test` sıfır hata ile geçmeden hiçbir alt görev tamamlandı sayılmayacaktır.

---

## 2. Alt Görevler (Sub-tasks)

### Görev 6.1: İyzico Ödeme İstemcisi ve Resilience4j Dayanıklılık Katmanı (Payment Gateway, Circuit Breaker & Fallback)
- [ ] 1. **Bağımlılıklar, Konfigürasyon & Gizli Anahtar Yönetimi:**
  - `pom.xml` dosyasına `io.github.resilience4j:resilience4j-spring-boot3` (veya Spring Boot 4 uyumlu Resilience4j starter/core modülleri) ve `org.springframework.boot:spring-boot-starter-aop` (Stage 5.4'ten mevcut değilse doğrulanır) ile test kapsamında `org.wiremock:wiremock-standalone` bağımlılıklarının eklenmesi.
  - `.env.example` ve `application.yaml` içine İyzico ayarlarının (`IYZICO_BASE_URL`, `IYZICO_API_KEY`, `IYZICO_SECRET_KEY`, `IYZICO_TIMEOUT_MS`) eklenmesi.
  - **Fail-Secure Secrets Kuralı:** `IyzicoProperties` (`@ConfigurationProperties(prefix = "iyzico")`) sınıfında API key ve secret key için asla hardcoded fallback değer bırakılmaması; prod/test dışı eksik yapılandırmada başlangıç doğrulaması (`@Validated` / `@NotBlank`).
  - `application.yaml` içine `resilience4j.circuitbreaker.instances.iyzicoPayment` (`slidingWindowSize`, `failureRateThreshold`, `waitDurationInOpenState`, `permittedNumberOfCallsInHalfOpenState`) ve `resilience4j.retry.instances.iyzicoPayment` (`maxAttempts = 3`, `waitDuration`, `retryExceptions`, `ignoreExceptions`) tanımlarının yazılması.
- [ ] 2. **DIP Ödeme İstemcisi ve Dayanıklı Servis Mimarisi:**
  - `payment.client.PaymentClient` interface'i (DIP):
    - `PaymentChargeResult charge(PaymentChargeRequest request)`
    - `PaymentRefundResult refund(PaymentRefundRequest request)`
  - `payment.client.IyzicoPaymentClient`: Spring `RestClient` kullanarak İyzico REST API'sine HMAC/Authorization başlıklarıyla bağlanır, connect/read timeout uygular, 4xx iş/kart hatalarını `PaymentRejectedException` (retry yapılmaz), 5xx/ağ hatalarını `PaymentGatewayException` (retry ve circuit breaker tetikler) olarak haritalar.
  - `payment.service.PaymentService` interface'i ve `PaymentServiceImpl`:
    - `@CircuitBreaker(name = "iyzicoPayment", fallbackMethod = "chargeFallback")` ve `@Retry(name = "iyzicoPayment")` anotasyonlarının sırasının doğru kurgulanması (`Retry` $\rightarrow$ `CircuitBreaker`).
    - `chargeFallback`: Devre açıkken veya tüm retry'lar tükendiğinde hatayı sessizce yutmaz; loglayıp fail-secure `BaseException(MessageType.PAYMENT_GATEWAY_UNAVAILABLE, HttpStatus.SERVICE_UNAVAILABLE)` fırlatır.
    - `refund` metodu için de aynı devre kesici ve fail-secure fallback (`REFUND_GATEWAY_UNAVAILABLE`) koruması sağlanır.
- [ ] 3. **TDD Test Paketi:**
  - `IyzicoPaymentClientWireMockTest`: WireMock ile 200 başarılı ödeme/iade, 402/400 yetersiz bakiye/geçersiz kart (retry edilmeden anında ret) ve 500/timeout ağ kesintisi senaryolarının testi.
  - `PaymentServiceTest`: 5xx hatalarında 3 kez retry yapıldığı, 4xx `PaymentRejectedException` durumunda retry yapılmadığı, hata eşiği aşılınca CircuitBreaker'ın `OPEN` durumuna geçip fallback ile `503 Service Unavailable` döndüğünün doğrulanması.

---

### Görev 6.1.1: Sıfır-İnsan Otomatik KYC (Iyzico Sub-Merchant Onboarding)
- [ ] 1. **Veritabanı Şema Güncellemesi (Flyway V10):**
  - `V10__add_sub_merchant_and_escrow_fields.sql`:
    - `users` tablosuna:
      - `tckn VARCHAR(11)`
      - `vkn VARCHAR(10)`
      - `iban VARCHAR(34)`
      - `sub_merchant_key VARCHAR(255) UNIQUE`
      - `sub_merchant_type VARCHAR(30)` (`PERSONAL`, `PRIVATE_COMPANY`, `LIMITED_OR_JOINT_STOCK_COMPANY`)
      - `is_payout_frozen BOOLEAN NOT NULL DEFAULT FALSE`
    - `tickets` tablosuna (Escrow ve turnike takibi için):
      - `payment_item_trans_id VARCHAR(255)`
      - `payout_status VARCHAR(30) NOT NULL DEFAULT 'HELD'` (`HELD`, `APPROVED`, `FROZEN`, `REFUNDED`)
      - `escrow_approved_at TIMESTAMP WITH TIME ZONE`
      - `used_at TIMESTAMP WITH TIME ZONE`
    - `idx_tickets_payout_status_event` ve `idx_users_payout_frozen` indekslerinin oluşturulması.
  - `User.java` ve `Ticket.java` varlıklarının yeni alanlarla güncellenmesi (`PayoutStatus` enum ve `SubMerchantType` enum).
- [ ] 2. **Sub-Merchant Client, Servis & KVKK Maskeleme:**
  - `payment.client.SubMerchantClient` interface'i (DIP) ve `IyzicoSubMerchantClient` (`RestClient` + Resilience4j koruması).
  - `payment.dto.SubMerchantOnboardingRequestDto`:
    - `@NotNull SubMerchantType subMerchantType`, `@NotBlank @Pattern` ile geçerli `iban` (TR IBAN formatı), şahıs/şahıs şirketi için 11 haneli `tckn` veya sermaye şirketi için 10 haneli `vkn` çapraz alan (cross-field) validasyonu.
  - `payment.dto.SubMerchantResponseDto`:
    - KVKK uyumu için `tckn`/`vkn` ve `iban` alanlarını maskeleyerek döner (örn. `TR** **** **** **** **34`, `*******1234`).
  - `payment.service.SubMerchantService` & `SubMerchantServiceImpl`:
    - Yalnızca `Role.ORGANIZER` rolündeki ve hesabı askıda olmayan (`!isSuspended`) kullanıcılar için çalışır.
    - Zaten `subMerchantKey` sahibi olan organizatörün mükerrer başvurusu `409 Conflict` (`SUB_MERCHANT_ALREADY_REGISTERED`) ile reddedilir.
    - Iyzico Sub-Merchant API başarılı yanıt döndüğünde `user.subMerchantKey` kaydedilir ve `user.isVerified = true` yapılır.
    - Iyzico doğrulaması başarısız olursa `isVerified` kesinlikle `false` kalır ve fail-secure `BaseException(SUB_MERCHANT_VERIFICATION_FAILED)` fırlatılır.
- [ ] 3. **REST API Ucu:**
  - `POST /api/v1/users/sub-merchant`:
    - `@PreAuthorize("hasRole('ORGANIZER')")`
    - Aktif kullanıcının kendi kimliği (`securityService.getAuthenticatedUserId()`) üzerinden işlem yapılır (IDOR kapalı).
- [ ] 4. **TDD Test Paketi:**
  - `SubMerchantServiceTest` (Unit): Bireysel (TCKN) ve kurumsal (VKN) başarılı onboarding + `isVerified = true`, mükerrer başvuru 409, Iyzico ret durumunda `isVerified = false` kalması ve KVKK maskeleme doğrulamaları.
  - `SubMerchantControllerTest` (`@WebMvcTest`): `ORGANIZER` 200 OK, `USER` 403 Forbidden, anonim 401 Unauthorized ve geçersiz IBAN/TCKN 400 Bad Request testleri.

---

### Görev 6.1.2: Otomatik Escrow Hakediş Motoru (Automated Payout Scheduler)
- [ ] 1. **Hakediş Servisi (`PayoutService` & `PayoutServiceImpl`):**
  - **Uygunluk Kriterleri:**
    - Etkinlik `EventStatus.COMPLETED` (veya bitiş tarihi `end_date + 48 saat < NOW()` olan `PUBLISHED`/`COMPLETED`) statüsünde olmalı.
    - Etkinlik üzerinde çözülmemiş (`PENDING`) fraud raporu bulunmamalı (`EventReportRepository`).
    - Organizatörün hesabı aktif olmalı (`!user.isSuspended && !user.isPayoutFrozen && user.subMerchantKey != null`).
    - Bilet `TicketStatus.COMPLETED` (veya `USED`) ve `PayoutStatus.HELD` durumunda olmalı.
  - **Komisyon Hesabı (`BigDecimal` Kuruş Hassasiyeti):**
    - `%10` platform komisyonu (`purchasePrice * 0.10`, `RoundingMode.HALF_UP`) düşülerek organizatör net hakediş tutarı (`purchasePrice - commission`) hesaplanır.
  - **İyzico Onay Çağrısı (`approvePaymentTransaction`) & İzolasyon:**
    - Her bilet için Iyzico'ya `paymentItemTransId` üzerinden onay çağrısı atılır; başarılı olursa biletin `payoutStatus = PayoutStatus.APPROVED` ve `escrowApprovedAt = Instant.now()` olarak güncellenir (bilet bazlı kısa `REQUIRES_NEW` transaction ile tek bir bileti etkileyen ağ hatasının diğer başarılı biletlerin commit'ini geri alması önlenir).
- [ ] 2. **Dağıtık Zamanlayıcı (`EscrowSettlementScheduler`):**
  - `@Scheduled(cron = "0 0 * * * *")` (Saatlik periyodik tarama).
  - Stage 5.7 standardıyla uyumlu olarak `DistributedLockService.tryLock("lock:scheduler:escrow-settlement", 0, 120_000)` ile sarılır; çoklu instance ortamında yalnızca leader instance çalışır.
  - Bellek taşmasını önlemek için uygun biletler `Pageable` batch (örn. `PageRequest.of(0, 200)`) ile işlenir.
- [ ] 3. **TDD Test Paketi:**
  - `PayoutServiceTest`: 48 saat dolmadan onaylanmama, açık fraud raporu veya `isPayoutFrozen` varken atlanma, %10 komisyon hesaplama doğruluğu, Iyzico onayında `PayoutStatus.APPROVED` geçişi ve tekil hata izolasyonu.
  - `EscrowSettlementSchedulerTest`: Dağıtık kilit alınamadığında taramanın atlandığı, alındığında ise çalıştırılıp `finally` içinde kilidin bırakıldığının doğrulanması.

---

### Görev 6.1.3: İade Dalgası (Refund Surge) ve Anomali Tespit Motoru
- [ ] 1. **Anomali Tespit Servisi (`RefundAnomalyService` & `RefundAnomalyDetectorScheduler`):**
  - `@Scheduled(cron = "0 */5 * * * *")` (5 dakikada bir tarama) + `DistributedLockService.tryLock("lock:scheduler:refund-anomaly", 0, 60_000)` leader-only kilidi.
  - **Anti-False-Positive Eşik Kuralı:**
    - Etkinliğin toplam geçerli + iade edilmiş bilet sayısı minimum hacmi sağlamalıdır (örn. `totalTickets >= 10`) — böylece 2 bilet satılıp 1'inin iade edilmesi (%50) gibi düşük hacimli durumlarda yanlış alarm üretilmez.
    - İade oranı `(REFUND_PENDING + REFUNDED) / totalTickets >= 0.20` (%20 ve üzeri) olduğunda anomali tetiklenir.
  - **Otomatik Devre Kesici (Auto-Freeze) Aksiyonları:**
    1. Organizatörün `user.setPayoutFrozen(true)` olarak kaydedilmesi (yeni etkinlik açma yetkisi ve hakediş çıkışı anında durdurulur).
    2. Etkinliğe ait `PayoutStatus.HELD` durumundaki tüm biletlerin toplu olarak `PayoutStatus.FROZEN` statüsüne çekilmesi.
    3. **DDD Sınırı Koruması:** Etkinliğin `SUSPENDED` statüsüne geçirilmesi ve Redis önbelleğinin temizlenmesi doğrudan `EventRepository` veya `CacheManager` ile değil, Stage 5.8 kuralına uygun olarak `EventService` üzerinden gerçekleştirilir.
    4. Aynı transaction içinde `OutboxEvent` (`RefundSurgeAlertEvent`) yazılarak Admin alarm bildirimi kuyruğa atılır.
- [ ] 2. **Yeni Etkinlik Açma Kilidi & Admin Çözüm Ucu:**
  - `EventServiceImpl.createEvent`: Organizatörün `user.isPayoutFrozen()` bayrağı `true` ise fail-secure `BaseException(MessageType.ORGANIZER_PAYOUT_FROZEN, HttpStatus.FORBIDDEN)` fırlatılır.
  - `PATCH /api/v1/users/{id}/payout-freeze` (`@PreAuthorize("hasRole('ADMIN')")`): Admin incelemesi sonrası organizatörün `isPayoutFrozen` kilidini açabilmesi/kapatabilmesi için denetimli yönetim ucu.
- [ ] 3. **TDD Test Paketi:**
  - `RefundAnomalyServiceTest`: %20 altı iadede işlem yapılmaması, düşük hacimde (`< 10` bilet) false-positive tetiklenmemesi, $\ge 20\%$ iade dalgasında `isPayoutFrozen = true`, `PayoutStatus.FROZEN`, `EventService` üzerinden `SUSPENDED` ve `OutboxEvent` üretiminin doğrulanması.
  - `EventServiceCreateFrozenTest`: `isPayoutFrozen = true` olan organizatörün yeni etkinlik açma isteğinin 403 Forbidden ile reddedilmesi.
  - `RefundAnomalyDetectorSchedulerTest`: Dağıtık kilit kontrolü.

---

### Görev 6.2: Saga Orchestrator (Bilet Satın Alma & Asenkron İade Telafi/Rollback Akışı)
- [ ] 1. **Saga Orkestrasyon Mimarisi (`OrderSagaOrchestrator`):**
  - **Mimari Kural (DB Connection Starvation Önlemi):** Dış HTTP çağrısı (`PaymentService.charge`) kesinlikle `@Transactional` sınırının **dışında** çalıştırılır. `OrderSagaOrchestrator`, `TicketServiceImpl.purchaseTicket` tarafından Redisson mutex (`lock:seat:{seatId}`) koruması altında çağrılır.
  - **Adım 1 — Rezervasyon & Bekleyen Bilet (Short Transaction 1):**
    - Stage 5.3 kuralları (Strict Hold-Before-Purchase, Lazy Expiration, IDOR kimlik el sıkışması, `PricingStrategy` dinamik fiyat hesabı, `@Version` Optimistic Locking) doğrulanır.
    - Bilet `TicketStatus.PENDING` statüsünde `tickets` tablosuna yazılır (koltuk bu aşamada `LOCKED` olarak kalır).
  - **Adım 2 — Dış Ödeme Çağrısı (No Transaction):**
    - `PaymentService.charge(...)` çağrılır ve İyzico'dan `paymentTransId` ile `paymentItemTransId` alınır.
  - **Adım 3a — Başarılı Finalizasyon (Short Transaction 2):**
    - Bilet `TicketStatus.COMPLETED`, `paymentTransId`, `paymentItemTransId` ve `PayoutStatus.HELD` alanlarıyla güncellenir.
    - Koltuk State Pattern ile `LOCKED` $\rightarrow$ `SOLD` geçirilir, `lockedBy = null`, `lockExpiresAt = null` yapılır.
    - Aynı transaction içinde `OutboxEvent` (`TicketPurchasedEvent`) atomik olarak `outbox_events` tablosuna yazılır.
    - Transaction commit sonrası Redis `hold:seat:{seatId}` anahtarı silinir.
  - **Adım 3b — Hata Telafisi (Compensation / Rollback):**
    - *Senaryo A (Ödeme Başarısız):* Adım 2 hata fırlatırsa telafi transaction'ı ile `PENDING` bilet `TicketStatus.CANCELLED` yapılır (koltuk kilit süresi dolmadıysa kullanıcı tekrar deneyebilsin diye `LOCKED` kalır veya isteğe bağlı serbest bırakılır).
    - *Senaryo B (Ödeme Başarılı, Adım 3a DB Finalize Çöktü):* İyzico'dan para çekilmiş ancak veritabanına yazılamamışsa (hayalet çekim riski), `catch` bloğu **otomatik olarak `PaymentService.refund(...)` telafi çağrısını** tetikler ve bileti `CANCELLED` işaretler; iade telafisi de başarısız olursa `OutboxEvent` (`PaymentCompensationFailedEvent`) / kritik hata logu ile acil müdahale kaydı bırakılır.
- [ ] 2. **Asenkron Bilet İade Akışı (`POST /api/v1/tickets/{id}/refund`):**
  - `@Idempotent` koruması altında çalışır.
  - Kullanıcı yalnızca kendi `COMPLETED` biletini (etkinlik başlamadan önce) veya `PENDING` biletini iptal/iade edebilir (IDOR koruması).
  - `COMPLETED` bilet iadesinde:
    - İlk adımda bilet `TicketStatus.REFUND_PENDING` statüsüne çekilir ve `OutboxEvent` (`TicketRefundRequestedEvent`) kaydedilir (veya `OrderSagaOrchestrator.executeRefundSaga` ile dış ödeme servisi `refund` çağrılır).
    - Ödeme servisi onayı geldiğinde bilet `TicketStatus.REFUNDED`, `PayoutStatus.REFUNDED` yapılır; koltuk `SoldSeatState` üzerindeki kontrollü iade geçişiyle `SOLD` $\rightarrow$ `AVAILABLE` durumuna döndürülür ve varsa bayat `hold:seat:{seatId}` temizlenir.
    - Ödeme servisi iadeyi reddederse/çökerse bilet `TicketStatus.REFUND_FAILED` statüsüne çekilir ve koltuk `SOLD` kalır (fail-secure).
- [ ] 3. **TDD Test Paketi:**
  - `OrderSagaOrchestratorTest` (Unit): Mutlu yol (`PENDING` $\rightarrow$ `charge` $\rightarrow$ `COMPLETED` + `SOLD` + `OutboxEvent`), ödeme reddi telafisi (`PENDING` $\rightarrow$ `CANCELLED`), ödeme başarılı + DB finalize hatasında otomatik `PaymentService.refund` kompanzasyonu, iade akışında `REFUND_PENDING` $\rightarrow$ `REFUNDED` + `AVAILABLE` ve hata durumunda `REFUND_FAILED` testleri.
  - `TicketServicePurchaseTest` ve `TicketControllerTest` güncellemeleri.

---

### Görev 6.3: Transactional Outbox Pattern & Poller (Dual-Write Güvenliği)
- [ ] 1. **Bağımlılık & Flyway V11 Şema Güncellemesi:**
  - `pom.xml` içine `org.springframework.kafka:spring-kafka` ve test kapsamında `org.springframework.kafka:spring-kafka-test` eklenmesi.
  - `V11__enhance_outbox_events_for_poller.sql`:
    - `outbox_events` tablosuna `retry_count INTEGER NOT NULL DEFAULT 0`, `last_error TEXT`, `processed_at TIMESTAMP WITH TIME ZONE` kolonlarının eklenmesi.
    - Poller tarama performansı için `idx_outbox_status_created_at` (`(status, created_at)`) composite indeksinin oluşturulması.
  - `OutboxEvent.java` varlığının ve `OutboxEventRepository` arayüzünün (`findByStatusOrderByCreatedAtAsc(OutboxStatus status, Pageable pageable)`) güncellenmesi.
- [ ] 2. **Kafka Producer Konfigürasyonu (`KafkaConfig` & `KafkaEventProducerService`):**
  - `application.yaml` içine `spring.kafka.bootstrap-servers` (`${KAFKA_BOOTSTRAP_SERVERS:localhost:9092}`), `acks=all`, `enable.idempotence=true`, `retries=3` ayarlarının tanımlanması.
  - `common.config.KafkaConfig`: `NewTopic` bean'leri ile konuların (`ticket-purchased`, `ticket-refund-requested`, `auth-otp-requested`, `refund-surge-alert` ve bunların `.DLT` karşılıkları) otomatik oluşturulması.
  - `notification.kafka.KafkaEventProducerService`: `KafkaTemplate<String, String>` ile mesajı `aggregateId.toString()` partition key'i vererek gönderir (aynı bilete ait olayların sıralı işlenmesi için) ve `.get(5, TimeUnit.SECONDS)` ile broker onayını senkron bekler.
- [ ] 3. **Outbox Poller (`OutboxPublisherService`):**
  - `@Scheduled(fixedDelay = 3000)` ile çalışır ve `DistributedLockService.tryLock("lock:scheduler:outbox-publisher", 0, 30_000)` ile multi-instance çakışması engellenir.
  - Her döngüde `Pageable` (örn. `PageRequest.of(0, 100)`) ile `OutboxStatus.PENDING` kayıtlar çekilir.
  - Kafka gönderimi başarılıysa `status = SENT`, `processedAt = Instant.now()` güncellenir.
  - Gönderim başarısız olursa `retryCount` artırılır, `lastError` kaydedilir; `retryCount >= 5` olduğunda kayıt `OutboxStatus.FAILED` statüsüne çekilerek zehirli mesajın kuyruğu tıkaması (head-of-line blocking) önlenir.
- [ ] 4. **TDD Test Paketi:**
  - `OutboxPublisherServiceTest` (Unit): `PENDING` $\rightarrow$ `SENT` geçişi, hata durumunda `retryCount` artışı, 5. hatada `FAILED` statüsüne geçiş, dağıtık kilit alınamadığında atlanma testi.
  - `OutboxKafkaIntegrationTest` (`@EmbeddedKafka` + `@DataJpaTest`/`@SpringBootTest`): DB transaction commit sonrası poller'ın mesajı Kafka topic'ine hatasız bastığının doğrulanması.

---

### Görev 6.4: Kafka Consumer, Retry & Dead Letter Queue (DLQ / DLT)
- [ ] 1. **Consumer Hata Yönetimi ve DLT Konfigürasyonu (`KafkaConfig`):**
  - `ConcurrentKafkaListenerContainerFactory` üzerinde `DefaultErrorHandler` yapılandırılması:
    - `DeadLetterPublishingRecoverer`: Hatalı mesajları otomatik olarak `<original-topic>.DLT` konusuna yönlendirir.
    - `FixedBackOff(1000L, 2L)` (ilk deneme + 2 retry = toplam 3 deneme).
    - `addNotRetryableExceptions(JsonProcessingException.class, IllegalArgumentException.class)`: Bozuk JSON / geçersiz şema mesajları retry beklemeden anında `.DLT` konusuna atılır.
- [ ] 2. **Tüketici Servisler (`NotificationConsumerService` & `DeadLetterConsumerService`):**
  - `NotificationConsumerService`: `ticket-purchased`, `ticket-refund-requested`, `auth-otp-requested` konularını dinler; mükerrer Kafka teslimatlarına (at-least-once delivery) karşı Redis idempotency anahtarı (`kafka:processed:{eventId}`) ile mesajı yalnızca bir kez işler.
  - `DeadLetterConsumerService`: `*.DLT` konularını dinler, kalıcı hata detaylarını (`topic`, `partition`, `offset`, `exception-message`) yapısal olarak loglar ve inceleme/alarm akışına düşürür.
- [ ] 3. **TDD Test Paketi:**
  - `KafkaDlqIntegrationTest` (`@EmbeddedKafka`):
    - Geçici hata fırlatan consumer'ın toplam 3 kez denendikten sonra mesajı `ticket-purchased.DLT` konusuna yönlendirdiği ve `DeadLetterConsumerService` tarafından yakalandığı.
    - Bozuk JSON (`JsonProcessingException`) gönderildiğinde retry yapılmadan doğrudan `.DLT` konusuna düştüğü.
    - Aynı `eventId` ile iki kez gelen mesajın yalnızca bir kez işlendiği (Consumer Idempotency) doğrulaması.

---

### Görev 6.5: QR Kod, PDF Bilet Üretim Motoru & Turnike Giriş Kontrolü
- [ ] 1. **Bağımlılıklar & Enum Güncellemesi:**
  - `pom.xml` içine `com.google.zxing:core`, `com.google.zxing:javase` ve `com.github.librepdf:openpdf` bağımlılıklarının eklenmesi.
  - `TicketStatus` enum'ına `USED` durumunun eklenmesi (`PENDING`, `COMPLETED`, `CANCELLED`, `REFUND_PENDING`, `REFUNDED`, `REFUND_FAILED`, `USED`).
- [ ] 2. **QR Kod ve PDF Servisleri:**
  - `notification.qrcode.QrCodeGeneratorService`:
    - Bilet için tahmin edilemez, kriptografik olarak güvenli `qr_code_hash` üretimi (UUID/SecureRandom + HMAC-SHA256 veya imzalı token).
    - Verilen hash string'inden ZXing `QRCodeWriter` ile `byte[]` PNG görseli üreten metot.
  - `notification.pdf.PdfTicketGeneratorService`:
    - OpenPDF `Document` & `PdfWriter` kullanarak bilet sahibinin adı, etkinlik adı/tarihi/mekanı, koltuk kodu, satın alma fiyatı ve gömülü QR kod PNG'sini içeren `byte[]` PDF dökümanı üretir.
- [ ] 3. **REST API Uçları & `GlobalResponseHandler` Uyumu:**
  - `GET /api/v1/tickets/{id}/pdf`:
    - `@PreAuthorize("hasRole('ADMIN') or @securityService.isTicketOwner(#id)")`
    - Yalnızca `COMPLETED` veya `USED` statüsündeki biletler için PDF üretilir (`PENDING`/`CANCELLED`/`REFUNDED` için `409 Conflict`).
    - `Content-Type: application/pdf` ve `Content-Disposition: attachment; filename="ticket-{id}.pdf"` başlıklarıyla `byte[]` döner.
    - **Kritik Güvence (`GlobalResponseHandler`):** `GlobalResponseHandler.supports(...)` metodunun `byte[]` / `Resource` dönüş tiplerini `ControllerResponse<T>` içine sarmayıp ham PDF akışını bozmadığı doğrulanır (gerekirse istisna kuralı eklenir).
  - `POST /api/v1/tickets/validate-qr`:
    - DTO: `QrValidationRequestDto` (`@NotBlank String qrCodeHash`, `@NotNull UUID eventId`) ve `QrValidationResponseDto`.
    - Güvenlik: Yalnızca ilgili etkinliğin organizatörü veya `ADMIN` turnike doğrulaması yapabilir (`@PreAuthorize("hasRole('ADMIN') or @securityService.isEventOrganizer(#request.eventId)")`).
    - **Çift Giriş (Double-Entry) Koruması:** `TicketRepository` üzerinde atomik koşullu güncelleme (`UPDATE Ticket t SET t.status = 'USED', t.usedAt = :now WHERE t.qrCodeHash = :hash AND t.eventId = :eventId AND t.status = 'COMPLETED'`) veya lock ile aynı QR kodun milisaniye farkıyla iki kez okutulması engellenir; zaten kullanılmışsa `409 Conflict` (`TICKET_ALREADY_USED`), geçersiz/iptal edilmişse `400`/`404` dönülür.
- [ ] 4. **TDD Test Paketi:**
  - `QrCodeGeneratorServiceTest` & `PdfTicketGeneratorServiceTest`: Geçerli PNG/PDF header (`%PDF-`) ve içerik doğrulaması.
  - `TicketQrValidationTest`: İlk okutmada `COMPLETED` $\rightarrow$ `USED` geçişi, ikinci okutmada `TICKET_ALREADY_USED` (409) reddi, başka etkinliğin biletini okutma reddi ve organizatör olmayan kullanıcının 403 alması.
  - `TicketPdfControllerTest` (`@WebMvcTest`): 200 OK `application/pdf` binary yanıtının JSON sarmalayıcıya (`ControllerResponse`) takılmadan ham `byte[]` olarak döndüğünün testi.

---

### Görev 6.6: GraphQL Katmanı (Salon Krokisi & Esnek Sorgulama)
- [ ] 1. **Bağımlılık & Şema Tanımı:**
  - `pom.xml` içine `org.springframework.boot:spring-boot-starter-graphql` ve test kapsamında `org.springframework.graphql:spring-graphql-test` eklenmesi.
  - `src/main/resources/graphql/schema.graphqls`:
    - `venueSeatMap(venueId: ID!): VenueSeatMap` (50.000 koltuklu MongoDB krokisinden yalnızca istenen alanların — örn. `sections`, `rows`, `capacity` — seçilebilmesi için).
    - `eventSeats(eventId: ID!, status: SeatStatus, block: String): [SeatSummary!]!`
  - `application.yaml`: `spring.graphql.graphiql.enabled=false` (varsayılan kapalı), yalnızca `application-dev.yaml` / `dev` profilinde aktif.
- [ ] 2. **Resolver, Güvenlik & Hata Yönetimi:**
  - `graphql.resolver.VenueSeatMapGraphQLResolver`:
    - `@QueryMapping` metotları doğrudan repository yerine `VenueSeatMapService` ve `SeatService` arayüzlerini (DIP) çağırır.
    - `@PreAuthorize("isAuthenticated()")` veya herkese açık okuma politikasına uygun güvenlik anotasyonları.
  - `SecurityConfig`: `/graphql` endpoint'inin JWT filtre zinciriyle uyumlu hale getirilmesi (GraphQL sorguları `POST /graphql` üzerinden geçtiği için CSRF kapalı API politikasına uyumlu yetkilendirme).
  - `graphql.exception.GraphQlExceptionResolver` (`DataFetcherExceptionResolverAdapter`): `BaseException` hatalarını yutmadan GraphQL `errors[].extensions` içine standart `code` (`MessageType`) ve `httpStatus` bilgisini yazarak fail-secure döner.
- [ ] 3. **TDD Test Paketi:**
  - `VenueSeatMapGraphQLResolverTest` (`@GraphQlTest`):
    - Yalnızca seçilen alt alanların (over-fetching olmadan) döndüğünün doğrulanması.
    - Olmayan mekan/etkinlik sorgusunda `GraphQlExceptionResolver` üzerinden yapısal GraphQL hata uzantısının (`NOT_FOUND`) döndüğünün testi.

---

### Görev 6.7: Asenkron E-posta Bildirimleri ve 2FA Korumalı Şifre Yönetimi
- [ ] 1. **E-posta Altyapısı & DIP Soyutlaması:**
  - `pom.xml` içine `org.springframework.boot:spring-boot-starter-mail` eklenmesi.
  - `.env.example` ve `application.yaml` içine SMTP değişkenlerinin (`MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`) eklenmesi (hardcoded şifre yok).
  - `notification.email.EmailSenderService` interface'i (DIP) ve `SmtpEmailSenderServiceImpl` (`JavaMailSender` ile HTML/metin şablon gönderimi).
  - `NotificationConsumerService` entegrasyonu:
    - `TicketPurchasedEvent` $\rightarrow$ Bilet onay + PDF ekli/bilgili e-posta.
    - `AuthOtpRequestedEvent` $\rightarrow$ 6 haneli doğrulama kodu e-postası.
    - `RefundSurgeAlertEvent` $\rightarrow$ Admin güvenlik alarm e-postası.
- [ ] 2. **Redis OTP Servisi & Brute-Force Koruması (`OtpService`):**
  - `auth.service.OtpService` interface'i ve `RedisOtpServiceImpl`:
    - `java.security.SecureRandom` ile 6 haneli tek kullanımlık OTP üretimi.
    - **Güvenlik Kuralı:** OTP kodu Redis'e (`otp:{purpose}:{email}`) açık metin (plaintext) yerine **SHA-256 hash** olarak 5 dakika (300 sn) TTL ile yazılır.
    - **Brute-Force Koruması:** Yanlış OTP girişlerinde deneme sayacı (`otp:attempts:{purpose}:{email}`) artırılır; 5 başarısız denemede OTP anahtarı Redis'ten silinir ve fail-secure `BaseException(OTP_MAX_ATTEMPTS_EXCEEDED)` fırlatılır.
    - Başarılı doğrulamada OTP tek kullanımlık olduğu için anında silinir.
- [ ] 3. **Şifre Yönetimi Uçları & Global Oturum İptali (Stage 5.6 Entegrasyonu):**
  - `POST /api/v1/auth/change-password/otp`: `@PreAuthorize("isAuthenticated()")` — aktif kullanıcının e-postasına OTP gönderim olayını Outbox/Kafka üzerinden tetikler.
  - `PATCH /api/v1/auth/change-password`: `@PreAuthorize("isAuthenticated()")` — `currentPassword`, `newPassword`, `otpCode` doğrulanır; BCrypt ile yeni parola kaydedilir ve `tokenBlacklistService.revokeAllUserTokens(email)` çağrılarak tüm cihazlardaki eski token'lar anında iptal edilir.
  - `POST /api/v1/auth/forgot-password`:
    - **User Enumeration Koruması:** E-posta sistemde kayıtlı olmasa dahi saldırgana bilgi sızdırmamak için dışarıya daima aynı `200 OK` ("Eğer e-posta kayıtlıysa doğrulama kodu gönderildi") yanıtı döner; yalnızca gerçek kullanıcı varsa OTP üretip asenkron gönderir.
  - `POST /api/v1/auth/reset-password`: `email`, `otpCode`, `newPassword` doğrulanır; şifre güncellenir ve `tokenBlacklistService.revokeAllUserTokens(email)` ile tüm aktif oturumlar düşürülür.
  - **Rate Limiting Entegrasyonu:** `RateLimitFilter` içindeki `TIER_3_CRITICAL` (10 sn'de 5 istek) listesine `/api/v1/auth/forgot-password`, `/api/v1/auth/reset-password`, `/api/v1/auth/change-password/otp` ve `/api/v1/auth/change-password` uçlarının eklenmesi.
- [ ] 4. **TDD Test Paketi:**
  - `OtpServiceTest`: SHA-256 hash saklama, tek kullanımlık doğrulama, süresi dolmuş OTP reddi ve 5 yanlış denemede OTP'nin kilitlenip silinmesi.
  - `AuthPasswordManagementTest` (Unit & MockMvc):
    - `change-password`: Yanlış mevcut şifre (400/401), geçersiz OTP (400), başarılı değişim sonrası `TokenBlacklistService.revokeAllUserTokens` çağrısı.
    - `forgot-password`: Kayıtlı ve kayıtsız e-posta için birebir aynı `200 OK` yanıtı (user enumeration koruması), kayıtsız e-posta için OTP üretilmemesi.
    - `reset-password`: Geçerli OTP ile şifre sıfırlama ve tüm cihaz oturumlarının iptali.
    - Tier 3 RateLimit doğrulaması.

---

## 3. Katı TDD ve Definition of Done (Aşama 6)
Aşama 6'nın tamamlanmış sayılması için aşağıdaki kriterlerin tümü sağlanmalıdır:
1. İyzico ödeme ve alt üye işyeri çağrıları `PaymentClient` / `SubMerchantClient` arayüzleri arkasında izole edilmeli; WireMock testlerinde 4xx hatalarının retry edilmediği, 5xx kesintilerinde CircuitBreaker + Fallback ile fail-secure `503 Service Unavailable` dönüldüğü doğrulanmalıdır.
2. `.env.example` içinde tüm yeni dış servis/SMTP gizli anahtar anahtarları belgelenmeli; Java sınıflarında veya `application.yaml` içinde hiçbir İyzico/SMTP kimlik bilgisi hardcoded fallback ile bırakılmamalıdır.
3. Flyway V10 ve V11 göçleri sorunsuz çalışmalı; Sub-Merchant KYC akışı KVKK maskelemesiyle çalışıp doğrulama hatasında `isVerified = false` kalmalıdır.
4. `EscrowSettlementScheduler` ve `RefundAnomalyDetectorScheduler` Stage 5.7 leader-only `DistributedLockService` koruması ve `Pageable` batch ile çalışmalı; iade dalgası (%20+, min hacim) tespitinde otomatik `isPayoutFrozen`, `PayoutStatus.FROZEN` ve `EventService` üzerinden `SUSPENDED` + cache evict tetiklenmelidir.
5. `OrderSagaOrchestrator` dış ödeme çağrısını DB transaction'ı dışında tutmalı; ödeme başarılı + DB finalize hatası durumunda otomatik iade telafisini (Compensation) eksiksiz çalıştırmalıdır.
6. `Ticket` / `Refund` / `Alert` işlemleriyle `OutboxEvent` aynı DB transaction'ında atomik kaydedilmeli; `OutboxPublisherService` mesajları `acks=all` + `enable.idempotence=true` ayarlı Kafka'ya aktarmalı ve `DefaultErrorHandler` kalıcı hataları 3 deneme sonunda (serileştirme hatalarını anında) `.DLT` konusuna yönlendirmelidir.
7. `GET /api/v1/tickets/{id}/pdf` ham `byte[]` PDF akışı `GlobalResponseHandler` tarafından bozulmadan dönmeli; `POST /api/v1/tickets/validate-qr` çift okutmayı atomik olarak engelleyip `409 Conflict` (`TICKET_ALREADY_USED`) üretmelidir.
8. `VenueSeatMapGraphQLResolver` salon krokisini over-fetching olmadan sunmalı, `GraphQlExceptionResolver` hataları fail-secure uzantılarla dönmelidir.
9. 2FA OTP korumalı şifre değişikliği ve şifre sıfırlama akışları brute-force / user-enumeration korumalı çalışmalı ve işlem sonrası `TokenBlacklistService.revokeAllUserTokens` ile tüm aktif oturumları sonlandırmalıdır.
10. `./mvnw clean test` komutu **0 hata, 0 başarısızlık** ile tamamlanmalıdır.
