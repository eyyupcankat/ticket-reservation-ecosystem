# Aşama 6: Dağıtık Sistemler, Ödeme, Escrow, Outbox, Kafka, Saga, QR/PDF ve GraphQL (Distributed Systems, Payments, Saga, Event-Driven & GraphQL)

## 1. Amaç ve Kapsam
Bu aşamada görevler **bağımlılık grafiğine göre** (Ödeme/KYC $\rightarrow$ Outbox/Kafka/DLQ $\rightarrow$ Saga $\rightarrow$ Escrow/Anomali $\rightarrow$ QR/PDF/GraphQL/2FA) sıralanmış olup hiçbir adımda geriye dönük refactor gerektirmeyecek şekilde kurgulanmıştır:

1. **İyzico Ödeme İstemcisi, DIP Mod Geçişi & Programatik Resilience4j (6.1):** Sistemde asla yerel cüzdan (`Wallet`) veya bakiye tutulmaz. Tüm ödeme ve iadeler `PaymentClient` arayüzü (DIP) arkasında soyutlanır:
   - `IyzicoPaymentClient` (`iyzico.mode=live`, varsayılan): Spring `RestClient` ile gerçek İyzico HTTP/HMAC sözleşmesine konuşur ve otomatik testlerde **WireMock** ile doğrulanır; gerçek İyzico Sandbox/Prod anahtarları `.env`'ye girildiği anda sıfır kod değişikliğiyle canlıya bağlanır.
   - `MockPaymentClient` (`iyzico.mode=mock`): Gerçek İyzico hesabı olmadan yerel `dev` ortamında (Swagger/curl) uçtan uca deneme yapılabilmesi için DIP tabanlı gerçekçi stub istemcisidir.
   - **Spring Boot 4.1.0 Uyumlu Resilience4j:** Starter auto-config uyumsuzluklarını ve AOP self-invocation tuzaklarını önlemek için core `resilience4j-circuitbreaker` ve `resilience4j-retry` kütüphaneleri `ResilienceConfig` (`CircuitBreakerRegistry`, `RetryRegistry`) üzerinden programatik olarak bağlanır; 4xx iş hataları retry edilmez, 5xx/ağ kesintisinde fail-secure `503 Service Unavailable` (`PAYMENT_GATEWAY_UNAVAILABLE`) fırlatılır.
2. **Sıfır-İnsan Otomatik KYC, KVKK Tokenization & Partial Unique Index (6.2):** Flyway **V10** göçüyle (`V10__add_sub_merchant_escrow_and_partial_ticket_index.sql` — *Aşama 5 V9 ile kapandığı için Aşama 6 V10'dan devam eder*):
   - **KVKK Tokenization:** TCKN, VKN ve IBAN değerleri **asla düz metin olarak veritabanında saklanmaz**. Yalnızca İyzico Sub-Merchant API'sine iletilir; yerel `users` tablosunda sadece `sub_merchant_key`, `sub_merchant_type`, maskeli kimlik/IBAN özeti (`identity_masked`, `iban_masked`) ve `is_payout_frozen` tutulur.
   - **PostgreSQL Partial Unique Index:** `tickets(seat_id)` üzerindeki global `UNIQUE` kısıtı kaldırılıp yalnızca aktif biletleri kapsayan (`WHERE status IN ('PENDING', 'COMPLETED', 'USED', 'REFUND_PENDING') AND is_deleted = false`) kısmi benzersiz indekse çevrilir; böylece iptal (`CANCELLED`) veya iade (`REFUNDED`) edilmiş koltuklar yeniden satılabilir.
3. **Transactional Outbox Pattern & Kafka Producer (6.3):** DB commit edilip Kafka'nın erişilemez olduğu durumlarda mesaj kaybını sıfırlamak için Flyway **V11** (`V11__enhance_outbox_events_for_poller.sql`) ile `outbox_events` tablosuna `retry_count`, `last_error`, `processed_at` eklenir. Leader-only `OutboxPublisherService` (`DistributedLockService`) `Pageable` batch ile `PENDING` olayları okuyup `acks=all` + `enable.idempotence=true` ayarlı Kafka'ya `aggregateId` partition key'iyle iletir.
4. **Kafka Consumer, Retry & Dead Letter Queue (6.4):** `DefaultErrorHandler` + `DeadLetterPublishingRecoverer` ile geçici hatalar 3 kez yeniden denenir; serileştirme/şema hataları (`JsonProcessingException`, `IllegalArgumentException`) doğrudan `.DLT` konusuna atılır. `NotificationConsumerService` Redis tabanlı idempotent tüketim sağlar, `DeadLetterConsumerService` ise kalıcı hataları yakalar.
5. **Saga Orchestrator — Kısa Kilitli 3 Fazlı Satın Alma & Asenkron İade (6.5):** Dış HTTP çağrısı boyunca ne PostgreSQL transaction'ı ne de Redisson mutex'i açık tutulur:
   - *Faz 1 (Kısa Mutex + Kısa Tx, ~20 ms):* `lock:seat:{seatId}` alınır, Hold-Before-Purchase, Lazy Expiration, IDOR ve `@Version` doğrulanır, `TicketStatus.PENDING` açılır, mutex bırakılır.
   - *Faz 2 (Lock & Tx Dışı):* `PaymentService.charge(...)` ile İyzico çağrısı yapılır (koltuk `LOCKED` + `Ticket` `PENDING` + Partial Unique Index korumalı olduğundan başka istek araya giremez).
   - *Faz 3 (Kısa Mutex + Kısa Tx, ~20 ms):* Başarıda `COMPLETED`, `LOCKED -> SOLD`, atomik `OutboxEvent("TicketPurchasedEvent")` ve post-commit `hold:seat` silme; ödeme hatasında `CANCELLED` telafisi; ödeme başarılı + DB finalize hatasında otomatik `PaymentService.refund` kompanzasyonu.
   - *Asenkron İade:* `POST /api/v1/tickets/{id}/refund` bileti `REFUND_PENDING` yapıp `OutboxEvent("TicketRefundRequestedEvent")` yazar; Kafka consumer (6.4 altyapısı) İyzico iadesini çalıştırıp sonucu `REFUNDED` (`SOLD -> AVAILABLE`) veya `REFUND_FAILED` olarak günceller.
6. **Otomatik Escrow Hakediş Motoru (6.6):** `EscrowSettlementScheduler` (leader-only `DistributedLockService` + `Pageable` batch) ile `end_date + 48 saat` itiraz penceresi dolmuş, açık fraud raporu olmayan ve `!isSuspended && !isPayoutFrozen` organizatörlerin `PayoutStatus.HELD` biletleri %10 platform komisyonu (`RoundingMode.HALF_UP`) hesaplanarak `approvePaymentTransaction` ile onaylanır.
7. **İade Dalgası (Refund Surge) & Anomali Tespit Motoru (6.7):** `RefundAnomalyDetectorScheduler` (leader-only kilit) minimum hacim ($\ge 10$ bilet) ve %20+ iade oranını yakaladığında `user.isPayoutFrozen = true`, `PayoutStatus.FROZEN`, `EventService` üzerinden DDD uyumlu `SUSPENDED` + cache evict, yeni etkinlik açma kilidi (`403 Forbidden`) ve Outbox üzerinden `RefundSurgeAlertEvent` admin alarmını tetikler.
8. **QR Kod, PDF Bilet Üretim Motoru & Turnike Giriş Kontrolü (6.8):** ZXing + OpenPDF ile bilet PDF üretimi (`GET /api/v1/tickets/{id}/pdf`, `GlobalResponseHandler` `byte[]` istisnası) ve `POST /api/v1/tickets/validate-qr` ile atomik `COMPLETED -> USED` turnike çift giriş engellemesi.
9. **GraphQL Katmanı (6.9):** MongoDB 50.000 koltuklu salon krokilerinde over-fetching'i önleyen `schema.graphqls`, DIP uyumlu `VenueSeatMapGraphQLResolver`, `dev`-only GraphiQL ve fail-secure `GraphQlExceptionResolver`.
10. **Asenkron E-posta Bildirimleri ve 2FA Korumalı Şifre Yönetimi (6.10):** Kafka + `EmailSenderService` (DIP), Redis SHA-256 hash'li 6 haneli `SecureRandom` OTP (5 dk TTL, max 5 deneme), user-enumeration korumalı `forgot-password`, `change-password` / `reset-password`, Stage 5.6 `TokenBlacklistService.revokeAllUserTokens(email)` entegrasyonu ve Tier 3 Rate Limiting.
11. **Katı TDD ve Definition of Done:** WireMock, `@EmbeddedKafka`, `@GraphQlTest`, `@WebMvcTest`, `@DataJpaTest` ve JUnit 5 + Mockito testleri eksiksiz yazılacak; `./mvnw clean test` sıfır hata ile geçmeden hiçbir alt görev tamamlandı sayılmayacaktır.

---

## 2. Alt Görevler (Sub-tasks)

### Görev 6.1: İyzico Ödeme İstemcisi, DIP Mod Geçişi ve Programatik Resilience4j (Payment Gateway, Circuit Breaker & Fallback)
- [ ] 1. **Bağımlılıklar, Konfigürasyon & Gizli Anahtar Yönetimi:**
  - `pom.xml` dosyasına Spring Boot 4.1.0 / Java 25 ile %100 uyumlu core Resilience4j modülleri (`io.github.resilience4j:resilience4j-circuitbreaker`, `io.github.resilience4j:resilience4j-retry`) ve test kapsamında `org.wiremock:wiremock-standalone` eklenmesi.
  - `.env.example` ve `application.yaml` içine İyzico ayarlarının (`IYZICO_MODE`, `IYZICO_BASE_URL`, `IYZICO_API_KEY`, `IYZICO_SECRET_KEY`, `IYZICO_TIMEOUT_MS`) tanımlanması.
  - **Fail-Secure Secrets Kuralı:** `IyzicoProperties` (`@ConfigurationProperties(prefix = "iyzico")`) içinde `apiKey` ve `secretKey` için asla hardcoded fallback değer bırakılmaz; `mode = live` iken eksik kimlik bilgisi başlangıçta fail-fast reddedilir.
  - `common.config.ResilienceConfig`: `CircuitBreakerRegistry` (`slidingWindowSize = 10`, `failureRateThreshold = 50`, `waitDurationInOpenState = 30s`, `permittedNumberOfCallsInHalfOpenState = 3`) ve `RetryRegistry` (`maxAttempts = 3`, `waitDuration = 500ms`, `retryExceptions = PaymentGatewayException`, `ignoreExceptions = PaymentRejectedException`) bean'lerinin programatik tanımlanması.
- [ ] 2. **DIP Ödeme İstemcisi, Mock/Live Stratejisi ve Dayanıklı Servis:**
  - `payment.client.PaymentClient` interface'i (DIP):
    - `PaymentChargeResult charge(PaymentChargeRequest request)`
    - `PaymentRefundResult refund(PaymentRefundRequest request)`
    - `void approveEscrow(String paymentItemTransId)`
  - `payment.client.IyzicoPaymentClient` (`@ConditionalOnProperty(name = "iyzico.mode", havingValue = "live", matchIfMissing = true)`): Spring `RestClient` + connect/read timeout + IYZWSv2/HMAC imza başlığı ile gerçek İyzico sözleşmesine bağlanır; 4xx iş/kart hatalarını `PaymentRejectedException` (retry edilmez), 5xx/ağ hatalarını `PaymentGatewayException` (retry + circuit breaker tetikler) olarak ayrıştırır.
  - `payment.client.MockPaymentClient` (`@ConditionalOnProperty(name = "iyzico.mode", havingValue = "mock")`): Gerçek İyzico hesabı olmadan `dev` profilinde Swagger/curl ile uçtan uca test yapılabilmesini sağlayan gerçekçi stub (deterministik test kartı/tutar kurallarıyla başarı ve ret senaryolarını destekler).
  - `payment.service.PaymentService` interface'i ve `PaymentServiceImpl`:
    - `CircuitBreaker.decorateSupplier` ve `Retry.decorateSupplier` (sıra: dışta Retry, içte CircuitBreaker veya politikaya uygun zincir) ile `PaymentClient` çağrılarını korur (AOP proxy self-invocation riski sıfırdır).
    - Fallback / `CallNotPermittedException` veya tükenen retry durumunda sessiz başarı dönmez; fail-secure `BaseException(MessageType.PAYMENT_GATEWAY_UNAVAILABLE, HttpStatus.SERVICE_UNAVAILABLE)` fırlatır.
- [ ] 3. **TDD Test Paketi:**
  - `IyzicoPaymentClientWireMockTest`: WireMock ile 200 başarılı ödeme/iade/escrow onayı, 400/402 yetersiz bakiye (retry edilmeden anında `PaymentRejectedException`) ve 500/timeout ağ kesintisi (`PaymentGatewayException`) testleri.
  - `PaymentServiceResilienceTest`: 5xx hatalarında 3 kez retry yapıldığı, 4xx `PaymentRejectedException` durumunda retry yapılmadığı, hata eşiği aşılınca CircuitBreaker'ın `OPEN` durumuna geçip fallback ile `503 Service Unavailable` döndüğünün doğrulanması.

---

### Görev 6.2: Sıfır-İnsan Otomatik KYC (Iyzico Sub-Merchant Onboarding), KVKK Tokenization & Partial Unique Index
- [ ] 1. **Veritabanı Şema Güncellemesi (Flyway V10):**
  - `V10__add_sub_merchant_escrow_and_partial_ticket_index.sql`:
    - `users` tablosuna (**KVKK Tokenization — düz metin TCKN/VKN/IBAN tutulmaz**):
      - `sub_merchant_key VARCHAR(255) UNIQUE`
      - `sub_merchant_type VARCHAR(30)` (`PERSONAL`, `PRIVATE_COMPANY`, `LIMITED_OR_JOINT_STOCK_COMPANY`)
      - `identity_masked VARCHAR(20)` (Örn. `*******1234`)
      - `iban_masked VARCHAR(34)` (Örn. `TR** **** **** **** **34`)
      - `is_payout_frozen BOOLEAN NOT NULL DEFAULT FALSE`
    - `tickets` tablosuna:
      - `payment_item_trans_id VARCHAR(255)` (İyzico escrow item işlem kimliği)
      - `payout_status VARCHAR(30) NOT NULL DEFAULT 'HELD'` (`HELD`, `APPROVED`, `FROZEN`, `REFUNDED`)
      - `escrow_approved_at TIMESTAMP WITH TIME ZONE`
      - `used_at TIMESTAMP WITH TIME ZONE`
      - **Partial Unique Index Dönüşümü:** `tickets(seat_id)` üzerindeki eski global `UNIQUE` kısıtı düşürülür (`ALTER TABLE tickets DROP CONSTRAINT ...`) ve yerine yalnızca aktif biletleri kapsayan kısmi benzersiz indeks oluşturulur:
        ```sql
        CREATE UNIQUE INDEX uk_tickets_active_seat
        ON tickets (seat_id)
        WHERE status IN ('PENDING', 'COMPLETED', 'USED', 'REFUND_PENDING') AND is_deleted = false;
        ```
    - `idx_tickets_payout_status_event` ve `idx_users_payout_frozen` indekslerinin oluşturulması.
  - `User.java` ve `Ticket.java` varlıklarının güncellenmesi (`Ticket.seatId` üzerinden `@Column(unique = true)` kaldırılır, DDL Partial Unique Index'e bırakılır; `PayoutStatus` ve `SubMerchantType` enum'ları eklenir).
- [ ] 2. **Sub-Merchant Client (Live/Mock), Servis & Maskeleme:**
  - `payment.client.SubMerchantClient` interface'i (DIP), `IyzicoSubMerchantClient` (`iyzico.mode=live`, Resilience4j korumalı) ve `MockSubMerchantClient` (`iyzico.mode=mock`).
  - `payment.dto.SubMerchantOnboardingRequestDto`:
    - `@NotNull SubMerchantType subMerchantType`, geçerli TR `iban` (`@Pattern`), şahıs/şahıs şirketi için 11 haneli `tckn` veya sermaye şirketi için 10 haneli `vkn` çapraz alan (cross-field) validasyonu.
  - `payment.dto.SubMerchantResponseDto`: `subMerchantKey`, `subMerchantType`, `identityMasked`, `ibanMasked`, `isVerified`.
  - `payment.service.SubMerchantService` & `SubMerchantServiceImpl`:
    - Yalnızca `Role.ORGANIZER` ve `!isSuspended` kullanıcılar başvurabilir; zaten `subMerchantKey` sahibi olan organizatörün mükerrer başvurusu `409 Conflict` (`SUB_MERCHANT_ALREADY_REGISTERED`) ile reddedilir.
    - İyzico doğrulaması başarılı olduğunda ham TCKN/VKN/IBAN bellekten düşürülür; DB'ye yalnızca `subMerchantKey`, `identityMasked`, `ibanMasked` ve `isVerified = true` yazılır.
    - İyzico doğrulaması başarısız olursa `isVerified` kesinlikle `false` kalır ve fail-secure `BaseException(SUB_MERCHANT_VERIFICATION_FAILED)` fırlatılır.
- [ ] 3. **REST API Ucu:**
  - `POST /api/v1/users/sub-merchant`: `@PreAuthorize("hasRole('ORGANIZER')")` (aktif JWT kullanıcısı üzerinden IDOR-güvenli işlem).
- [ ] 4. **TDD Test Paketi:**
  - `SubMerchantServiceTest` (Unit): Bireysel (TCKN) ve kurumsal (VKN) onboarding, DB'ye düz metin hassas veri yazılmayıp maskeli özet + `subMerchantKey` kaydedildiği, `isVerified = true` geçişi, mükerrer kayıt 409 ve Iyzico ret durumunda `isVerified = false` doğrulamaları.
  - `TicketPartialUniqueIndexTest` (`@DataJpaTest`): Aynı `seat_id` için `CANCELLED`/`REFUNDED` bilet varken yeni `PENDING` bilet açılabildiği, ancak iki aktif (`PENDING`/`COMPLETED`) biletin PostgreSQL tarafından reddedildiğinin testi.
  - `SubMerchantControllerTest` (`@WebMvcTest`): `ORGANIZER` 200 OK, `USER` 403, anonim 401 ve geçersiz IBAN/TCKN 400 testleri.

---

### Görev 6.3: Transactional Outbox Pattern & Kafka Producer (Dual-Write Güvenliği)
- [ ] 1. **Bağımlılık & Flyway V11 Şema Güncellemesi:**
  - `pom.xml` içine `org.springframework.kafka:spring-kafka` ve test kapsamında `org.springframework.kafka:spring-kafka-test` eklenmesi.
  - `V11__enhance_outbox_events_for_poller.sql`:
    - `outbox_events` tablosuna `retry_count INTEGER NOT NULL DEFAULT 0`, `last_error TEXT`, `processed_at TIMESTAMP WITH TIME ZONE` kolonlarının eklenmesi.
    - `idx_outbox_status_created_at` (`(status, created_at)`) composite indeksinin oluşturulması.
  - `OutboxEvent.java` ve `OutboxEventRepository` (`findByStatusOrderByCreatedAtAsc(OutboxStatus status, Pageable pageable)`) güncellemeleri.
- [ ] 2. **Kafka Producer & Topic Konfigürasyonu (`KafkaConfig` & `KafkaEventProducerService`):**
  - `application.yaml`: `spring.kafka.bootstrap-servers` (`${KAFKA_BOOTSTRAP_SERVERS:localhost:9092}`), producer `acks=all`, `enable.idempotence=true`, `retries=3`.
  - `common.config.KafkaConfig`: `NewTopic` bean'leri (`ticket-purchased`, `ticket-refund-requested`, `auth-otp-requested`, `refund-surge-alert` ve bunların `.DLT` karşılıkları).
  - `notification.kafka.KafkaEventProducerService`: `KafkaTemplate<String, String>` ile mesajı `aggregateId.toString()` partition key'iyle gönderir (aynı varlığa ait olayların sırasını garanti eder) ve broker onayını zaman aşımıyla senkron bekler.
- [ ] 3. **Outbox Poller (`OutboxPublisherService`):**
  - `@Scheduled(fixedDelay = 3000)` + `DistributedLockService.tryLock("lock:scheduler:outbox-publisher", 0, 30_000)` leader-only dağıtık kilidi.
  - `Pageable` (`PageRequest.of(0, 100)`) ile `OutboxStatus.PENDING` kayıtlar çekilir; başarılı gönderimde `status = SENT`, `processedAt = Instant.now()` güncellenir.
  - Hata durumunda `retryCount++`, `lastError` kaydedilir; `retryCount >= 5` ise zehirli kaydın kuyruğu tıkamasını önlemek için `OutboxStatus.FAILED` işaretlenir.
- [ ] 4. **TDD Test Paketi:**
  - `OutboxPublisherServiceTest` (Unit): `PENDING` $\rightarrow$ `SENT`, hata anında `retryCount` artışı, 5. hatada `FAILED` geçişi ve dağıtık kilit alınamadığında atlanma testleri.
  - `OutboxKafkaIntegrationTest` (`@EmbeddedKafka`): Outbox kaydının poller tarafından Kafka konusuna doğru partition key ile iletildiğinin doğrulanması.

---

### Görev 6.4: Kafka Consumer, Retry & Dead Letter Queue (DLQ / DLT)
- [ ] 1. **Consumer Hata Yönetimi ve DLT Konfigürasyonu (`KafkaConfig`):**
  - `ConcurrentKafkaListenerContainerFactory` üzerinde `DefaultErrorHandler` + `DeadLetterPublishingRecoverer`:
    - `FixedBackOff(1000L, 2L)` (1 ilk deneme + 2 retry = toplam 3 deneme).
    - `addNotRetryableExceptions(JsonProcessingException.class, IllegalArgumentException.class)`: Bozuk JSON / geçersiz şema mesajları retry beklemeden anında `<topic>.DLT` konusuna yönlendirilir.
    - 3 deneme sonunda kurtarılamayan mesajlar otomatik olarak `<original-topic>.DLT` (örn. `ticket-purchased.DLT`) konusuna orijinal hata header'larıyla taşınır.
- [ ] 2. **Idempotent Consumer & DLT Consumer (`NotificationConsumerService`, `DeadLetterConsumerService`):**
  - `NotificationConsumerService`: `ticket-purchased`, `ticket-refund-requested`, `auth-otp-requested`, `refund-surge-alert` konularını dinler; at-least-once teslimat kaynaklı mükerrer işlemeyi önlemek için Redis dedup anahtarı (`kafka:processed:{outboxEventId}`, TTL: 24 saat) kullanır.
  - `DeadLetterConsumerService`: `*.DLT` konularını dinleyip `topic`, `partition`, `offset`, `exception-message` bilgilerini yapısal hata loguna düşürür (kendisi asla sonsuz retry döngüsüne girmez).
- [ ] 3. **TDD Test Paketi:**
  - `KafkaDlqIntegrationTest` (`@EmbeddedKafka`):
    - Sürekli hata fırlatan mesajın 3 deneme sonunda `ticket-purchased.DLT` konusuna düştüğü ve `DeadLetterConsumerService` tarafından yakalandığı.
    - `JsonProcessingException` (not-retryable) durumunda beklemeden doğrudan `.DLT` konusuna yönlendirildiği.
    - Aynı `outboxEventId` ile iki kez gelen mesajın yalnızca 1 kez işlendiği (Consumer Idempotency) doğrulaması.

---

### Görev 6.5: Saga Orchestrator (Kısa Kilitli 3 Fazlı Satın Alma & Asenkron İade Telafisi)
- [ ] 1. **Satın Alma Saga Orkestrasyonu (`OrderSagaOrchestrator`):**
  - **Kritik Mimari Kural (Zero Lock/Tx Starvation):** Dış İyzico HTTP çağrısı boyunca **ne PostgreSQL `@Transactional` ne de Redisson `lock:seat:{seatId}` mutex'i açık tutulur**.
  - **Faz 1 — Rezervasyon & `PENDING` Bilet (Kısa Mutex + Kısa Tx, ~20 ms):**
    - `DistributedLockService` ile `lock:seat:{seatId}` alınır.
    - `TicketPurchaseTransactionDelegate` içinde Stage 5.3 kuralları (Strict Hold-Before-Purchase, Lazy Expiration, IDOR kimlik el sıkışması, `PricingStrategy` dinamik fiyat, `@Version`) doğrulanır ve `TicketStatus.PENDING` kaydı veritabanına yazılır (koltuk `LOCKED` kalır; Partial Unique Index aynı koltuğa ikinci `PENDING` bilet açılmasını DB seviyesinde de kilitler).
    - Transaction commit edilir ve Redisson mutex **hemen bırakılır**.
  - **Faz 2 — Dış Ödeme Çağrısı (Lock & Transaction Dışı):**
    - `PaymentService.charge(...)` çağrılır; başarılı olursa `paymentTransId` ve `paymentItemTransId` alınır.
  - **Faz 3a — Finalizasyon (Kısa Mutex + Kısa Tx, ~20 ms):**
    - `lock:seat:{seatId}` yeniden alınır; kısa DB transaction'ında bilet `COMPLETED` (`paymentTransId`, `paymentItemTransId`, `PayoutStatus.HELD`) yapılır, koltuk State Pattern ile `LOCKED` $\rightarrow$ `SOLD` geçirilir (`lockedBy = null`, `lockExpiresAt = null`), aynı transaction içinde `OutboxEvent("TicketPurchasedEvent")` yazılır.
    - Commit sonrası `hold:seat:{seatId}` silinir ve mutex bırakılır.
  - **Faz 3b — Telafi / Rollback (Compensation):**
    - *Ödeme Başarısız:* Kısa mutex + Tx ile `PENDING` bilet `CANCELLED` yapılır (Partial Unique Index serbest kalır, koltuk kilit süresi geçmediyse kullanıcı yeniden deneyebilir).
    - *Ödeme Başarılı Ancak Faz 3a DB Finalize Çöktü:* Hayalet çekimi önlemek için `catch` bloğu **otomatik `PaymentService.refund(paymentTransId)`** kompanzasyonunu tetikler ve bileti `CANCELLED` işaretler; iade telafisi de başarısız olursa kritik alarm + `OutboxEvent("PaymentCompensationFailedEvent")` kaydı bırakılır.
- [ ] 2. **Gerçek Asenkron Bilet İade Akışı (`POST /api/v1/tickets/{id}/refund` + Kafka Consumer):**
  - `@Idempotent` koruması altında çalışan controller/servis ucu:
    - `COMPLETED` bilet için (etkinlik başlamamışsa ve sahiplik/ADMIN geçerliyse) bileti `TicketStatus.REFUND_PENDING` statüsüne çeker ve aynı DB transaction'ında `OutboxEvent("TicketRefundRequestedEvent")` kaydeder (istemciye hızlı `202 Accepted` / `200 OK` döner).
  - **Kafka Consumer Tarafı (`RefundEventConsumer` — 6.4 Altyapısı Üzerinde):**
    - `ticket-refund-requested` mesajını tüketir, `PaymentService.refund(paymentTransId)` çağrısını yapar.
    - Başarılıysa kısa DB transaction'ında bilet `TicketStatus.REFUNDED` & `PayoutStatus.REFUNDED` yapılır, koltuk kontrollü iade geçişiyle `SOLD` $\rightarrow$ `AVAILABLE` durumuna çekilir (Partial Unique Index serbest kalır) ve bayat `hold:seat:{seatId}` temizlenir.
    - Kalıcı hata / ret durumunda bilet `TicketStatus.REFUND_FAILED` olarak güncellenir ve koltuk `SOLD` kalır (fail-secure).
- [ ] 3. **TDD Test Paketi:**
  - `OrderSagaOrchestratorTest` (Unit): Mutlu yol (Faz 1 $\rightarrow$ mutex serbest $\rightarrow$ Faz 2 $\rightarrow$ Faz 3a + `OutboxEvent`), ödeme reddi telafisi (`PENDING` $\rightarrow$ `CANCELLED`), ödeme başarılı + Faz 3a DB hatasında otomatik `PaymentService.refund` kompanzasyonu.
  - `AsyncRefundFlowTest`: `REFUND_PENDING` + Outbox yazımı, Kafka consumer'ın `PaymentService.refund` başarısında `REFUNDED` + `SOLD -> AVAILABLE` yapması, hata durumunda `REFUND_FAILED` bırakması.
  - `TicketServicePurchaseTest` ve `TicketControllerTest` güncellemeleri.

---

### Görev 6.6: Otomatik Escrow Hakediş Motoru (Automated Payout Scheduler)
- [ ] 1. **Hakediş Servisi (`PayoutService` & `PayoutServiceImpl`):**
  - **Uygunluk Kriterleri:**
    - Etkinlik `EventStatus.COMPLETED` veya bitiş tarihi `end_date + 48 saat < NOW()` (itiraz penceresi dolmuş).
    - Etkinlik üzerinde çözülmemiş (`PENDING`) fraud raporu yok (`EventReportRepository`).
    - Organizatör aktif (`!user.isSuspended && !user.isPayoutFrozen && user.subMerchantKey != null`).
    - Bilet `TicketStatus.COMPLETED` (veya `USED`) ve `PayoutStatus.HELD` durumunda.
  - **%10 Komisyon Hesabı & Bilet Bazlı İzolasyon:**
    - `BigDecimal` kuruş hassasiyeti (`RoundingMode.HALF_UP`) ile %10 platform komisyonu ve %90 net organizatör hakedişi hesaplanır.
    - Her bilet için `PaymentService.approveEscrow(ticket.paymentItemTransId)` çağrılır; başarıda `PayoutStatus.APPROVED` ve `escrowApprovedAt = Instant.now()` ayrı kısa transaction (`REQUIRES_NEW`) ile kaydedilir (tekil ağ hatası batch'in geri kalanını bozmaz).
- [ ] 2. **Dağıtık Zamanlayıcı (`EscrowSettlementScheduler`):**
  - `@Scheduled(cron = "0 0 * * * *")` + `DistributedLockService.tryLock("lock:scheduler:escrow-settlement", 0, 120_000)` leader-only kilidi ve `Pageable` (`PageRequest.of(0, 200)`) batch işleme.
- [ ] 3. **TDD Test Paketi:**
  - `PayoutServiceTest`: 48 saat dolmadan onaylanmama, açık fraud raporu veya `isPayoutFrozen` varken bloke kalma, %10 komisyon doğruluğu, `APPROVED` geçişi ve tekil hata izolasyonu.
  - `EscrowSettlementSchedulerTest`: Dağıtık kilit alındığında / alınamadığında davranış testi.

---

### Görev 6.7: İade Dalgası (Refund Surge) ve Anomali Tespit Motoru
- [ ] 1. **Anomali Tespit Servisi (`RefundAnomalyService` & `RefundAnomalyDetectorScheduler`):**
  - `@Scheduled(cron = "0 */5 * * * *")` + `DistributedLockService.tryLock("lock:scheduler:refund-anomaly", 0, 60_000)` leader-only kilidi.
  - **Anti-False-Positive Eşik Kuralı:**
    - Minimum satış hacmi (`totalTickets >= 10`) sağlanmalı ve iade oranı `(REFUND_PENDING + REFUNDED) / totalTickets >= 0.20` (%20+) olmalıdır.
  - **Otomatik Devre Kesici (Auto-Freeze) Aksiyonları:**
    1. Organizatörün `user.setPayoutFrozen(true)` yapılması.
    2. Etkinliğe ait `PayoutStatus.HELD` biletlerin toplu olarak `PayoutStatus.FROZEN` statüsüne çekilmesi.
    3. **DDD & Cache Sınırı:** Etkinliğin `SUSPENDED` statüsüne alınması ve `events` Redis önbelleğinin temizlenmesi doğrudan `EventRepository`/`CacheManager` yerine `EventService` üzerinden gerçekleştirilir.
    4. Aynı transaction içinde `OutboxEvent("RefundSurgeAlertEvent")` yazılarak Kafka (6.3/6.4) üzerinden Admin alarmı tetiklenir.
- [ ] 2. **Yeni Etkinlik Açma Kilidi & Admin Yönetim Ucu:**
  - `EventServiceImpl.createEvent`: `organizer.isPayoutFrozen() == true` ise fail-secure `BaseException(MessageType.ORGANIZER_PAYOUT_FROZEN, HttpStatus.FORBIDDEN)` fırlatılır.
  - `PATCH /api/v1/users/{id}/payout-freeze` (`@PreAuthorize("hasRole('ADMIN')")`): Admin incelemesi sonrası organizatörün payout blokesini yönetme ucu.
- [ ] 3. **TDD Test Paketi:**
  - `RefundAnomalyServiceTest`: %20 altı iadede aksiyon yok, düşük hacimde (`< 10`) false-positive koruması, $\ge 20\%$ iade dalgasında `isPayoutFrozen = true`, `PayoutStatus.FROZEN`, `EventService` üzerinden `SUSPENDED` ve `OutboxEvent` kaydı.
  - `EventServiceCreateFrozenTest`: `isPayoutFrozen = true` organizatörün yeni etkinlik açma denemesinde 403 Forbidden doğrulaması.
  - `RefundAnomalyDetectorSchedulerTest`: Dağıtık kilit kontrolü.

---

### Görev 6.8: QR Kod, PDF Bilet Üretim Motoru & Turnike Giriş Kontrolü
- [ ] 1. **Bağımlılıklar & Enum Güncellemesi:**
  - `pom.xml` içine `com.google.zxing:core`, `com.google.zxing:javase` ve `com.github.librepdf:openpdf` eklenmesi.
  - `TicketStatus` enum'ına `USED` durumunun eklenmesi.
- [ ] 2. **QR Kod & PDF Servisleri:**
  - `notification.qrcode.QrCodeGeneratorService`: Kriptografik `qr_code_hash` üretimi ve ZXing `QRCodeWriter` ile `byte[]` PNG üretimi.
  - `notification.pdf.PdfTicketGeneratorService`: OpenPDF ile katılımcı, etkinlik, mekan, koltuk, fiyat ve gömülü QR kod görselini içeren `byte[]` PDF dökümanı üretimi.
- [ ] 3. **REST API Uçları & `GlobalResponseHandler` Uyumu:**
  - `GET /api/v1/tickets/{id}/pdf`:
    - `@PreAuthorize("hasRole('ADMIN') or @securityService.isTicketOwner(#id)")`
    - Yalnızca `COMPLETED` veya `USED` biletler için PDF üretilir (`PENDING`/`CANCELLED`/`REFUNDED` $\rightarrow$ `409 Conflict`).
    - `Content-Type: application/pdf`, `Content-Disposition: attachment; filename="ticket-{id}.pdf"`.
    - **`GlobalResponseHandler` Güvencesi:** `byte[]` / `Resource` dönüş tiplerinin `ControllerResponse<T>` JSON sarmalayıcısına girmeden ham PDF olarak dönmesi doğrulanır.
  - `POST /api/v1/tickets/validate-qr`:
    - DTO: `QrValidationRequestDto` (`@NotBlank String qrCodeHash`, `@NotNull UUID eventId`), `QrValidationResponseDto`.
    - `@PreAuthorize("hasRole('ADMIN') or @securityService.isEventOrganizer(#request.eventId)")`
    - **Atomik Çift Giriş Koruması:** Koşullu DB güncellemesi (`WHERE qrCodeHash = :hash AND eventId = :eventId AND status = 'COMPLETED'`) ile aynı QR'ın iki turnikede eşzamanlı okutulması engellenir; kullanılmış bilette `409 Conflict` (`TICKET_ALREADY_USED`), geçersiz/iptal/yanlış etkinlik biletinde fail-secure `400`/`404` dönülür.
- [ ] 4. **TDD Test Paketi:**
  - `QrCodeGeneratorServiceTest` & `PdfTicketGeneratorServiceTest`: PNG decode round-trip ve `%PDF-` magic header doğrulaması.
  - `TicketQrValidationTest`: İlk okutmada `COMPLETED` $\rightarrow$ `USED`, ikinci okutmada 409, başka etkinlik bileti reddi ve RBAC 403 testleri.
  - `TicketPdfControllerTest` (`@WebMvcTest`): `application/pdf` ham `byte[]` yanıtının JSON'a sarılmadığının doğrulaması.

---

### Görev 6.9: GraphQL Katmanı (Salon Krokisi & Esnek Sorgulama)
- [ ] 1. **Bağımlılık & Şema Tanımı:**
  - `pom.xml` içine `org.springframework.boot:spring-boot-starter-graphql` ve test kapsamında `org.springframework.graphql:spring-graphql-test` eklenmesi.
  - `src/main/resources/graphql/schema.graphqls`:
    - `venueSeatMap(venueId: ID!): VenueSeatMap` (MongoDB salon krokisinden over-fetching olmadan seçici alan sorgusu).
    - `eventSeats(eventId: ID!, status: SeatStatus, block: String): [SeatSummary!]!`
  - `spring.graphql.graphiql.enabled=false` (varsayılan kapalı, yalnızca `dev` profilinde açık).
- [ ] 2. **Resolver, Güvenlik & Hata Yönetimi:**
  - `graphql.resolver.VenueSeatMapGraphQLResolver`: DIP uyumlu olarak yalnızca `VenueSeatMapService` ve `SeatService` arayüzlerini kullanır.
  - `SecurityConfig`: `/graphql` endpoint'inin JWT filtre zinciri ve `@PreAuthorize` ile korunması.
  - `graphql.exception.GraphQlExceptionResolver` (`DataFetcherExceptionResolverAdapter`): `BaseException` hatalarını stack trace sızdırmadan standart GraphQL error extensions (`code`, `httpStatus`) formatına çevirir.
- [ ] 3. **TDD Test Paketi:**
  - `VenueSeatMapGraphQLResolverTest` (`@GraphQlTest`): Seçici alan sorgusu, olmayan mekan için `NOT_FOUND` GraphQL error extension ve filtreli `eventSeats` doğrulaması.

---

### Görev 6.10: Asenkron E-posta Bildirimleri ve 2FA Korumalı Şifre Yönetimi
- [ ] 1. **E-posta Altyapısı & DIP Soyutlaması:**
  - `pom.xml` içine `org.springframework.boot:spring-boot-starter-mail` eklenmesi.
  - `.env.example` ve `application.yaml` içine SMTP değişkenleri (`MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`) eklenmesi (hardcoded şifre yok).
  - `notification.email.EmailSenderService` interface'i (DIP) ve `SmtpEmailSenderServiceImpl` (`dev` profili için opsiyonel log-only / MailHog desteği).
  - `NotificationConsumerService` üzerinden `TicketPurchasedEvent`, `AuthOtpRequestedEvent` ve `RefundSurgeAlertEvent` için asenkron e-posta gönderimi.
- [ ] 2. **Redis OTP Servisi & Brute-Force Koruması (`OtpService`):**
  - `auth.service.OtpService` ve `RedisOtpServiceImpl`:
    - `SecureRandom` ile 6 haneli OTP üretimi; Redis'te (`otp:{purpose}:{email}`, TTL: 300 sn) **SHA-256 hash** olarak saklanır (asla düz metin değil).
    - Yanlış denemelerde `otp:attempts:{purpose}:{email}` sayacı artırılır; 5. başarısız denemede OTP anında silinir ve `BaseException(OTP_MAX_ATTEMPTS_EXCEEDED)` fırlatılır.
    - Başarılı doğrulamada OTP tek kullanımlık olarak silinir.
- [ ] 3. **Şifre Yönetimi Uçları & Global Oturum İptali:**
  - `POST /api/v1/auth/change-password/otp` (`@PreAuthorize("isAuthenticated()")`): Aktif kullanıcıya OTP olayını Outbox/Kafka üzerinden tetikler.
  - `PATCH /api/v1/auth/change-password` (`@PreAuthorize("isAuthenticated()")`): `currentPassword`, `newPassword`, `otpCode` doğrulanır $\rightarrow$ BCrypt güncellemesi $\rightarrow$ Stage 5.6 `tokenBlacklistService.revokeAllUserTokens(email)`.
  - `POST /api/v1/auth/forgot-password`: **User Enumeration Koruması** — kayıtlı olmayan e-postada bile aynı `200 OK` yanıtını döner, yalnızca kayıtlı kullanıcı için arka planda OTP üretir.
  - `POST /api/v1/auth/reset-password`: `email`, `otpCode`, `newPassword` doğrulanır $\rightarrow$ şifre güncellenir $\rightarrow$ `tokenBlacklistService.revokeAllUserTokens(email)`.
  - `RateLimitFilter` `TIER_3_CRITICAL` listesine bu 4 auth ucunun eklenmesi.
- [ ] 4. **TDD Test Paketi:**
  - `OtpServiceTest`: SHA-256 hash saklama, tek kullanımlık doğrulama, TTL süresi aşımı ve 5 yanlış denemede iptal.
  - `AuthPasswordManagementTest` (Unit & MockMvc): `change-password` (yanlış şifre, yanlış OTP, başarılı + `revokeAllUserTokens`), `forgot-password` user enumeration koruması, `reset-password` ve Tier 3 Rate Limit doğrulaması.

---

## 3. Katı TDD ve Definition of Done (Aşama 6)
Aşama 6'nın tamamlanmış sayılması için aşağıdaki kriterlerin tümü sağlanmalıdır:
1. `PaymentClient` / `SubMerchantClient` arayüzleri `iyzico.mode=live|mock` DIP geçişini desteklemeli; WireMock testlerinde 4xx hatalarının retry edilmediği, 5xx kesintilerinde programatik Resilience4j CircuitBreaker + Fallback ile fail-secure `503 Service Unavailable` dönüldüğü doğrulanmalıdır.
2. `.env.example` içinde tüm İyzico ve SMTP değişkenleri belgelenmeli; kodda ve config'de hardcoded kimlik bilgisi bırakılmamalıdır.
3. Flyway V10 (`users` KVKK tokenization + `tickets` escrow + `uk_tickets_active_seat` Partial Unique Index) ve V11 (`outbox_events` poller alanları) göçleri sorunsuz çalışmalı; iptal/iade edilmiş koltukların yeniden satılabildiği `@DataJpaTest` ile doğrulanmalıdır.
4. `OutboxPublisherService` mesajları `acks=all` + `enable.idempotence=true` ayarlı Kafka'ya aktarmalı; `DefaultErrorHandler` kalıcı hataları 3 deneme sonunda (serileştirme hatalarını anında) `.DLT` konusuna yönlendirmeli ve consumer idempotency sağlanmalıdır.
5. `OrderSagaOrchestrator` dış İyzico çağrısı sırasında ne DB transaction'ını ne de Redisson mutex'ini açık tutmalı; ödeme başarılı + DB finalize hatası durumunda otomatik iade kompanzasyonunu çalıştırmalı ve asenkron iade akışı Kafka üzerinden `REFUNDED` / `REFUND_FAILED` sonucuna ulaşmalıdır.
6. `EscrowSettlementScheduler` ve `RefundAnomalyDetectorScheduler` leader-only dağıtık kilit ve `Pageable` batch ile çalışmalı; %20+ (min hacim $\ge 10$) iade dalgasında otomatik `isPayoutFrozen`, `PayoutStatus.FROZEN`, `EventService` üzerinden `SUSPENDED` + cache evict ve Outbox alarmı tetiklenmelidir.
7. `GET /api/v1/tickets/{id}/pdf` ham `byte[]` PDF akışı `GlobalResponseHandler` tarafından bozulmadan dönmeli; `POST /api/v1/tickets/validate-qr` çift okutmayı atomik olarak engelleyip `409 Conflict` (`TICKET_ALREADY_USED`) üretmelidir.
8. `VenueSeatMapGraphQLResolver` salon krokisini over-fetching olmadan sunmalı, `GraphQlExceptionResolver` hataları fail-secure uzantılarla dönmelidir.
9. 2FA OTP korumalı şifre değişikliği ve şifre sıfırlama akışları brute-force / user-enumeration korumalı çalışmalı ve işlem sonrası `TokenBlacklistService.revokeAllUserTokens` ile tüm aktif oturumları sonlandırmalıdır.
10. `./mvnw clean test` komutu **0 hata, 0 başarısızlık** ile tamamlanmalıdır.
