# Aşama 6: Dağıtık Sistemler, Ödeme, Escrow, Outbox, Kafka, Saga, QR/PDF ve GraphQL (Distributed Systems, Payments, Saga, Event-Driven & GraphQL)

## 1. Amaç ve Kapsam
Bu aşamada görevler **bağımlılık grafiğine göre** (Ödeme/KYC $\rightarrow$ Outbox/Kafka/DLQ $\rightarrow$ Saga $\rightarrow$ Escrow/Anomali $\rightarrow$ QR/PDF/GraphQL/2FA) sıralanmış olup hiçbir adımda geriye dönük refactor gerektirmeyecek şekilde kurgulanmıştır:

1. **İyzico Ödeme İstemcisi, DIP Mod Geçişi & Programatik Resilience4j (6.1):** Sistemde asla yerel cüzdan (`Wallet`) veya bakiye tutulmaz. Tüm ödeme ve iadeler `PaymentClient` arayüzü (DIP) arkasında soyutlanır:
   - `IyzicoPaymentClient` (`iyzico.mode=live`, varsayılan): Spring `RestClient` ile gerçek İyzico HTTP/HMAC sözleşmesine konuşur ve otomatik testlerde **WireMock** ile doğrulanır; gerçek İyzico Sandbox/Prod anahtarları `.env`'ye girildiği anda sıfır kod değişikliğiyle canlıya bağlanır.
   - `MockPaymentClient` (`iyzico.mode=mock`): Gerçek İyzico hesabı olmadan yerel `dev` ortamında (Swagger/curl) uçtan uca deneme yapılabilmesi için DIP tabanlı gerçekçi stub istemcisidir.
   - **Spring Boot 4.1.0 Uyumlu Resilience4j:** Starter auto-config uyumsuzluklarını ve AOP self-invocation tuzaklarını önlemek için core `resilience4j-circuitbreaker` ve `resilience4j-retry` kütüphaneleri `ResilienceConfig` (`CircuitBreakerRegistry`, `RetryRegistry`) üzerinden programatik olarak bağlanır; 4xx iş hataları retry edilmez, 5xx/ağ kesintisinde fail-secure `503 Service Unavailable` (`PAYMENT_GATEWAY_UNAVAILABLE`) fırlatılır.
2. **Sıfır-İnsan Otomatik KYC, KVKK Tokenization & Partial Unique Index (6.2):** Flyway **V10** göçüyle (`V10__add_sub_merchant_escrow_and_partial_ticket_index.sql` — *Aşama 5 V9 ile kapandığı için Aşama 6 V10'dan devam eder*):
   - **KVKK Tokenization:** TCKN, VKN ve IBAN değerleri **asla düz metin olarak veritabanında saklanmaz**. Yalnızca İyzico Sub-Merchant API'sine iletilir; yerel `users` tablosunda sadece `sub_merchant_key`, `sub_merchant_type`, maskeli kimlik/IBAN özeti (`identity_masked`, `iban_masked`) ve `is_payout_frozen` tutulur.
   - **Pazaryeri Komisyon & Escrow Kolonları:** `tickets` tablosuna `payment_item_trans_id`, `payout_status`, `platform_commission`, `organizer_net_amount`, `escrow_approved_at` ve `used_at` kolonları eklenir; böylece 6.5 ödeme anında hesaplanan %10 komisyon / %90 organizatör payı kalıcı olarak saklanır ve Aşama 7.4 analitik sorgularında doğrudan kullanılır.
   - **PostgreSQL Partial Unique Index:** `tickets(seat_id)` üzerindeki global `UNIQUE` kısıtı kaldırılıp yalnızca aktif biletleri kapsayan (`WHERE status IN ('PENDING', 'COMPLETED', 'USED', 'REFUND_PENDING') AND is_deleted = false`) kısmi benzersiz indekse çevrilir; böylece iptal (`CANCELLED`) veya iade (`REFUNDED`) edilmiş koltuklar yeniden satılabilir.
3. **Transactional Outbox Pattern & Kafka Producer (6.3):** DB commit edilip Kafka'nın erişilemez olduğu durumlarda mesaj kaybını sıfırlamak için Flyway **V11** (`V11__enhance_outbox_events_for_poller.sql`) ile `outbox_events` tablosuna `priority`, `retry_count`, `next_retry_at`, `last_error`, `processed_at` eklenir (`priority` sayesinde OTP gibi düşük gecikmeli olaylar yoğun bilet trafiğinde Head-of-Line Blocking'e takılmaz; `next_retry_at` ile exponential backoff uygulanarak kısa süreli Kafka kesintilerinde kayıtların anında `FAILED` olması önlenir). Leader-only `OutboxPublisherService` (`DistributedLockService`) `Pageable` batch ile zamanı gelmiş `PENDING` olayları (`priority DESC, created_at ASC`) okuyup tip-güvenli `event_type -> topic` eşlemesiyle `acks=all` + `enable.idempotence=true` ayarlı Kafka'ya `aggregateId` partition key'i ve standart Kafka Header'ları (`X-Outbox-Event-Id`, `X-Event-Type`) ile iletir; her kaydı ayrı kısa transaction'da (`TransactionTemplate`/`REQUIRES_NEW`) `SENT` işaretler.
4. **Kafka Consumer, Retry & Dead Letter Queue (6.4):** `DefaultErrorHandler` + `DeadLetterPublishingRecoverer` ile geçici hatalar 3 kez yeniden denenir; serileştirme/şema hataları (`JsonProcessingException`, `IllegalArgumentException`) doğrudan `.DLT` konusuna atılır. `NotificationConsumerService` bildirim ve kritik finansal alarm konularını (`ticket-purchased`, `ticket-refunded`, `auth-otp-requested`, `refund-surge-alert`, `payment-compensation-failed`) dinler ve OCP/DIP uyumuyla şimdiden `EmailSenderService` arayüzünü (`LoggingEmailSenderService` varsayılan implementasyonuyla; 6.10'da consumer'a dokunmadan `SmtpEmailSenderServiceImpl` takılacak şekilde) kullanır. Consumer-group bazlı **iki aşamalı atomik Redis idempotency** (`kafka:processed:{consumerGroup}:{outboxEventId}` — başlangıçta `SET NX EX 60` ile `"PROCESSING"`, başarıda `SET EX 86400` ile `"DONE"`, hata anında `DEL`; Redis kesintisinde fail-secure exception ile Kafka retry/DLT) kullanılarak pod crash / OOMKill anında sessiz mesaj kaybı önlenir. `DeadLetterConsumerService` ise `DeadLetterPublishingRecoverer` içermeyen ayrı `dltKafkaListenerContainerFactory` üzerinden çalışarak sonsuz `.DLT.DLT` döngüsüne girmeden kalıcı hataları yakalar.
5. **Saga Orchestrator — Kısa Kilitli 3 Fazlı Satın Alma & Zombi `PENDING` Temizliği (6.5a):** Dış HTTP çağrısı boyunca ne PostgreSQL transaction'ı ne de Redisson mutex'i açık tutulur:
   - *Faz 1 (Kısa Mutex + Kısa Tx, ~20 ms):* `lock:seat:{seatId}` alınır, Hold-Before-Purchase, Lazy Expiration, IDOR, organizatör KYC (`subMerchantKey != null`), `@Version` doğrulanır; 9:59 sınır yarışını önlemek için kalan hold süresi < 2 dk ise `seat.lockExpiresAt` ve `hold:seat` TTL'i `NOW() + 2 dk` olarak uzatılır; %10 `platform_commission` / %90 `organizer_net_amount` hesaplanıp `TicketStatus.PENDING` açılır (`uk_tickets_active_seat` çakışması anlamlı `409 Conflict` / `TICKET_PURCHASE_IN_PROGRESS` olarak yakalanır), mutex bırakılır. (`TicketStatus.USED`, `REFUND_PENDING`, `REFUNDED`, `REFUND_FAILED` enum değerleri de 6.5b/6.6 bağımlılığı nedeniyle bu aşamada hazır hale getirilir.)
   - *Faz 2 (Lock & Tx Dışı):* `PaymentService.charge(...)` ile İyzico çağrısı yapılır (`subMerchantKey`, `subMerchantPrice = organizerNetAmount` ve pod çökmesi sonrası mutabakat izlenebilirliği için deterministik `conversationId = ticket.id` bu aşamada iletilir; koltuk `LOCKED` + `Ticket` `PENDING` + Partial Unique Index korumalı olduğundan başka istek araya giremez).
   - *Faz 3 (Kısa Mutex + Kısa Tx, ~20 ms & Lock-Dışı Kompanzasyon):* Koltuğun hâlâ aynı kullanıcıya `LOCKED` olduğu doğrulanır; geçerliyse `COMPLETED`, kriptografik `qr_code_hash` üretimi, `LOCKED -> SOLD`, atomik `OutboxEvent("TicketPurchasedEvent")` ve post-commit `hold:seat` silme yapılır. Ödeme hatasında `CANCELLED` telafisi; ödeme başarılı ancak kilit düşmüş/başkasına geçmişse veya DB finalize çökmüşse **Redisson mutex ve DB transaction bırakıldıktan sonra** otomatik `PaymentService.refund` kompanzasyonu çalışır.
   - *Stale `PENDING` Temizleyici (Ghost Charge Korumalı):* Faz 2 sırasında pod çökmesi sonucu sahipsiz kalan `PENDING` biletlerin (`created_at < NOW() - 15 dk`) Partial Unique Index'i sonsuza kadar bloke etmesini önlemek için leader-only temizleyici job **Keyset Pagination** (`WHERE id > :lastId ORDER BY id ASC`, `Limit.of(200)`) ile bunları `CANCELLED` yapar ve hayalet çekim (ghost charge) riskinin operasyonel olarak görünür kalması için aynı transaction içinde `OutboxEvent("PaymentCompensationFailedEvent")` admin mutabakat alarmı üretir.
6. **Asenkron Bilet İade Akışı & Event Choreography (6.5b):** `POST /api/v1/tickets/{id}/refund` yalnızca `COMPLETED` ve **`payoutStatus == PayoutStatus.HELD`** olan bileti (`PUBLISHED` etkinlikte başlamamış olma şartıyla; `CANCELLED` veya `SUSPENDED` etkinliklerde kullanıcı mağduriyetini önlemek için tarih şartı aranmaksızın; `COMPLETED` etkinlikte reddedilerek) `REFUND_PENDING` yapıp `OutboxEvent("TicketRefundRequestedEvent")` yazar; yalnızca `RefundEventConsumer` (6.4 altyapısı, ayrı consumer grubu) bu konuyu tüketir. Deterministik `conversationId` ile çağrılan iadede `PaymentGatewayException` (5xx) retry/DLT'ye bırakılır, retry sırasında gelen "already refunded" durumu idempotent başarı olarak ele alınır, gerçek `PaymentRejectedException` (4xx) ise doğrudan `REFUND_FAILED` olur; başarıda `SoldSeatState.releaseForRefund` ile `SOLD -> AVAILABLE` yapılır ve bildirim için `OutboxEvent("TicketRefundedEvent")` üretilir.
7. **Otomatik Escrow Hakediş Motoru (6.6):** `EscrowSettlementScheduler` (leader-only `DistributedLockService` + pagination drift ve poison-pill kilitlenmesini önleyen **Keyset Pagination** `WHERE id > :lastId ORDER BY id ASC`, `Limit.of(200)`) ile `event.status IN ('PUBLISHED', 'COMPLETED')` (`SUSPENDED`/`CANCELLED`/`DRAFT` kesinlikle hariç), `end_date + 48 saat` itiraz penceresi dolmuş, açık fraud raporu olmayan ve `!isSuspended && !isPayoutFrozen` organizatörlerin `PayoutStatus.HELD` biletleri, 6.5a'da hesaplanan %10 komisyon / %90 net hakediş tutarları doğrulanarak `approvePaymentTransaction` ile onaylanır (ağ timeout'u sonrası tekrar denemede "already approved" yanıtı idempotent başarı kabul edilir).
8. **İade Dalgası (Refund Surge) & Anomali Tespit Motoru (6.7):** `RefundAnomalyDetectorScheduler` (leader-only kilit) yalnızca aktif (`event.status = 'PUBLISHED'`) etkinlikleri tarar (`SUSPENDED` etkinlikler tekrar taranmadığı için alarm spam'i oluşmaz; `!organizer.isPayoutFrozen` filtresi konulmadığı için dondurulmuş bir organizatörün diğer aktif `PUBLISHED` etkinliklerinde çıkabilecek yeni bir iade dalgası da kör noktada kalmadan yakalanır). Yalnızca gerçekten satılmış biletlerden oluşan payda (`COMPLETED`, `USED`, `REFUND_PENDING`, `REFUNDED`, `REFUND_FAILED`; `PENDING`/`CANCELLED` hariç) üzerinden minimum hacim ($\ge 10$ bilet) ve %20+ iade oranını yakaladığında `user.isPayoutFrozen = true`, ilgili etkinliğin `PayoutStatus.HELD` biletlerini `PayoutStatus.FROZEN`, `EventService` üzerinden DDD uyumlu `SUSPENDED` + cache evict, yeni etkinlik açma kilidi (`403 Forbidden`) ve Outbox üzerinden `RefundSurgeAlertEvent` admin alarmını tetikler; admin inceleme sonrası blokesini kaldırdığında ilgili `FROZEN` biletlerin `HELD` statüsüne döndürülerek 6.6 hakediş akışına yeniden dahil edilmesi desteklenir.
9. **QR Kod, PDF Bilet Üretim Motoru & Turnike Giriş Kontrolü (6.8):** 6.5a'da bilet finalizasyonunda üretilen `qr_code_hash` (partial unique index `WHERE qr_code_hash IS NOT NULL` ile O(log N) erişim) üzerinden ZXing + OpenPDF ile `TIER_2` Rate Limit korumalı bilet PDF üretimi (`GET /api/v1/tickets/{id}/pdf`, `GlobalResponseHandler` `byte[]` istisnası) ve `POST /api/v1/tickets/validate-qr` ile etkinliğin `SUSPENDED`/`CANCELLED` olmadığını da doğrulayan atomik `COMPLETED -> USED` turnike çift giriş engellemesi.
10. **GraphQL Katmanı (6.9):** MongoDB 50.000 koltuklu salon krokilerinde tek ham JSON yerine yapısal alanlar (`blocks`, `sections`, `rows` veya `block` filtresi) üzerinden over-fetching'i gerçekten önleyen `schema.graphqls` (sayfalanmış ve üst limitli `eventSeats` sorgusu dahil), DIP uyumlu `VenueSeatMapGraphQLResolver`, `dev`-only GraphiQL ve `BaseException` ile Spring Security (`AccessDeniedException`/`AuthenticationException`) hatalarını güvenli sınıflandıran fail-secure `GraphQlExceptionResolver`.
11. **Asenkron E-posta Bildirimleri ve 2FA Korumalı Şifre Yönetimi (6.10):** 6.4'te tanımlanan `EmailSenderService` (DIP) arayüzüne `SmtpEmailSenderServiceImpl` eklenmesi (consumer refactor'u gerektirmeden), yüksek öncelikli Outbox (`priority = 10`, `SENT` sonrası hassas OTP payload `"[REDACTED]"` maskelemesi ve `auth-otp-requested` Kafka topic'inde kısa `retention.ms = 600000` [10 dk] ile) sayesinde Head-of-Line Blocking ve log kalıntısından korunan Redis SHA-256 hash'li 6 haneli `SecureRandom` OTP (5 dk TTL, max 5 deneme, e-posta bazlı 60 sn resend cooldown), user-enumeration korumalı `forgot-password`, `change-password` / `reset-password`, Stage 5.6 `TokenBlacklistService.revokeAllUserTokens(email)` entegrasyonu ve Tier 3 Rate Limiting.
12. **Katı TDD ve Definition of Done:** WireMock, `@EmbeddedKafka`, `@GraphQlTest`, `@WebMvcTest`, `@DataJpaTest` ve JUnit 5 + Mockito testleri eksiksiz yazılacak; `./mvnw clean test` sıfır hata ile geçmeden hiçbir alt görev tamamlandı sayılmayacaktır.

---

## 2. Alt Görevler (Sub-tasks)

### Görev 6.1: İyzico Ödeme İstemcisi, DIP Mod Geçişi ve Programatik Resilience4j (Payment Gateway, Circuit Breaker & Fallback)
- [x] 1. **Bağımlılıklar, Konfigürasyon & Gizli Anahtar Yönetimi:**
  - `pom.xml` dosyasına Spring Boot 4.1.0 / Java 25 ile %100 uyumlu core Resilience4j modülleri (`io.github.resilience4j:resilience4j-circuitbreaker`, `io.github.resilience4j:resilience4j-retry`) ve test kapsamında `org.wiremock:wiremock-standalone` eklenmesi.
  - `.env.example` ve `application.yaml` içine İyzico ayarlarının (`IYZICO_MODE`, `IYZICO_BASE_URL`, `IYZICO_API_KEY`, `IYZICO_SECRET_KEY`, `IYZICO_TIMEOUT_MS`) tanımlanması.
  - **Fail-Secure Secrets Kuralı:** `IyzicoProperties` (`@ConfigurationProperties(prefix = "iyzico")`) içinde `apiKey` ve `secretKey` için asla hardcoded fallback değer bırakılmaz; `mode = live` iken eksik kimlik bilgisi başlangıçta fail-fast reddedilir.
  - `common.config.ResilienceConfig`: `CircuitBreakerRegistry` (`slidingWindowSize = 10`, `failureRateThreshold = 50`, `waitDurationInOpenState = 30s`, `permittedNumberOfCallsInHalfOpenState = 3`) ve `RetryRegistry` (`maxAttempts = 3`, `waitDuration = 500ms`, `retryExceptions = PaymentGatewayException`, `ignoreExceptions = PaymentRejectedException`) bean'lerinin programatik tanımlanması.
- [x] 2. **DIP Ödeme İstemcisi, Mock/Live Stratejisi ve Dayanıklı Servis:**
  - `payment.client.PaymentClient` interface'i (DIP):
    - `PaymentChargeResult charge(PaymentChargeRequest request)`
    - `PaymentRefundResult refund(PaymentRefundRequest request)`
    - `void approveEscrow(String paymentItemTransId)`
  - `payment.client.IyzicoPaymentClient` (`@ConditionalOnProperty(name = "iyzico.mode", havingValue = "live", matchIfMissing = true)`): Spring `RestClient` + connect/read timeout + IYZWSv2/HMAC imza başlığı ile gerçek İyzico sözleşmesine bağlanır; 4xx iş/kart hatalarını `PaymentRejectedException` (retry edilmez), 5xx/ağ hatalarını `PaymentGatewayException` (retry + circuit breaker tetikler) olarak ayrıştırır.
  - `payment.client.MockPaymentClient` (`@ConditionalOnProperty(name = "iyzico.mode", havingValue = "mock")`): Gerçek İyzico hesabı olmadan `dev` profilinde Swagger/curl ile uçtan uca test yapılabilmesini sağlayan gerçekçi stub (deterministik test kartı/tutar kurallarıyla başarı ve ret senaryolarını destekler).
  - `payment.service.PaymentService` interface'i ve `PaymentServiceImpl`:
    - `CircuitBreaker.decorateSupplier` ve `Retry.decorateSupplier` (sıra: dışta Retry, içte CircuitBreaker veya politikaya uygun zincir) ile `PaymentClient` çağrılarını korur (AOP proxy self-invocation riski sıfırdır).
    - Fallback / `CallNotPermittedException` veya tükenen retry durumunda sessiz başarı dönmez; fail-secure `BaseException(MessageType.PAYMENT_GATEWAY_UNAVAILABLE, HttpStatus.SERVICE_UNAVAILABLE)` fırlatır.
- [x] 3. **TDD Test Paketi:**
  - `IyzicoPaymentClientWireMockTest`: WireMock ile 200 başarılı ödeme/iade/escrow onayı, 400/402 yetersiz bakiye (retry edilmeden anında `PaymentRejectedException`) ve 500/timeout ağ kesintisi (`PaymentGatewayException`) testleri.
  - `PaymentServiceResilienceTest`: 5xx hatalarında 3 kez retry yapıldığı, 4xx `PaymentRejectedException` durumunda retry yapılmadığı, hata eşiği aşılınca CircuitBreaker'ın `OPEN` durumuna geçip fallback ile `503 Service Unavailable` döndüğünün doğrulanması.

---

### Görev 6.2: Sıfır-İnsan Otomatik KYC (Iyzico Sub-Merchant Onboarding), KVKK Tokenization & Partial Unique Index
- [x] 1. **Veritabanı Şema Güncellemesi (Flyway V10):**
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
      - `platform_commission NUMERIC(19, 2)` (%10 platform komisyonu — 6.5 ödeme anında hesaplanıp kalıcı tutulur; 6.6 ve 7.4 analitik için kullanılır)
      - `organizer_net_amount NUMERIC(19, 2)` (%90 organizatör net payı — 6.5'te İyzico `subMerchantPrice` olarak iletilir)
      - `escrow_approved_at TIMESTAMP WITH TIME ZONE`
      - `used_at TIMESTAMP WITH TIME ZONE`
      - **Partial Unique Index Dönüşümü:** `tickets(seat_id)` üzerindeki eski global `UNIQUE` kısıtı düşürülür (`ALTER TABLE tickets DROP CONSTRAINT IF EXISTS ...`) ve yerine yalnızca aktif biletleri kapsayan kısmi benzersiz indeks oluşturulur:
        ```sql
        CREATE UNIQUE INDEX uk_tickets_active_seat
        ON tickets (seat_id)
        WHERE status IN ('PENDING', 'COMPLETED', 'USED', 'REFUND_PENDING') AND is_deleted = false;
        ```
    - `idx_tickets_payout_status_event` ve `idx_users_payout_frozen` indekslerinin oluşturulması.
  - `User.java` ve `Ticket.java` varlıklarının güncellenmesi (`Ticket.seatId` üzerinden `@Column(unique = true)` kaldırılır, DDL Partial Unique Index'e bırakılır; `PayoutStatus` ve `SubMerchantType` enum'ları ile `platformCommission`, `organizerNetAmount`, `usedAt`, `escrowApprovedAt` alanları eklenir).
  - **KYC'siz Organizatör Kuralı (6.5 & `DataInitializer` Uyumu):** Organizatörün `subMerchantKey`'i olmadan (`subMerchantKey == null`) bilet satışı fail-secure `BaseException(MessageType.ORGANIZER_KYC_REQUIRED, HttpStatus.CONFLICT)` ile reddedilir (`DataInitializer` `dev` organizatörlerine de test amaçlı mock `subMerchantKey` atanır).
- [x] 2. **Sub-Merchant Client (Live/Mock), Servis & Maskeleme:**
  - `payment.client.SubMerchantClient` interface'i (DIP), `IyzicoSubMerchantClient` (`iyzico.mode=live`, Resilience4j korumalı) ve `MockSubMerchantClient` (`iyzico.mode=mock`).
  - `payment.dto.SubMerchantOnboardingRequestDto`:
    - `@NotNull SubMerchantType subMerchantType`, geçerli TR `iban` (`@Pattern`), şahıs/şahıs şirketi için 11 haneli `tckn` veya sermaye şirketi için 10 haneli `vkn` çapraz alan (cross-field) validasyonu.
  - `payment.dto.SubMerchantResponseDto`: `subMerchantKey`, `subMerchantType`, `identityMasked`, `ibanMasked`, `isVerified`.
  - `payment.service.SubMerchantService` & `SubMerchantServiceImpl`:
    - Yalnızca `Role.ORGANIZER` ve `!isSuspended` kullanıcılar başvurabilir; zaten `subMerchantKey` sahibi olan organizatörün mükerrer başvurusu `409 Conflict` (`SUB_MERCHANT_ALREADY_REGISTERED`) ile reddedilir.
    - İyzico doğrulaması başarılı olduğunda ham TCKN/VKN/IBAN bellekten düşürülür; DB'ye yalnızca `subMerchantKey`, `identityMasked`, `ibanMasked` ve `isVerified = true` yazılır.
    - İyzico doğrulaması başarısız olursa `isVerified` kesinlikle `false` kalır ve fail-secure `BaseException(SUB_MERCHANT_VERIFICATION_FAILED)` fırlatılır.
- [x] 3. **REST API Ucu:**
  - `POST /api/v1/users/sub-merchant`: `@PreAuthorize("hasRole('ORGANIZER')")` (aktif JWT kullanıcısı üzerinden IDOR-güvenli işlem).
- [x] 4. **TDD Test Paketi:**
  - `SubMerchantServiceTest` (Unit): Bireysel (TCKN) ve kurumsal (VKN) onboarding, DB'ye düz metin hassas veri yazılmayıp maskeli özet + `subMerchantKey` kaydedildiği, `isVerified = true` geçişi, mükerrer kayıt 409 ve Iyzico ret durumunda `isVerified = false` doğrulamaları.
  - `TicketPartialUniqueIndexTest` (`@DataJpaTest`): Aynı `seat_id` için `CANCELLED`/`REFUNDED` bilet varken yeni `PENDING` bilet açılabildiği, ancak iki aktif (`PENDING`/`COMPLETED`) biletin PostgreSQL tarafından reddedildiğinin testi.
  - `SubMerchantControllerTest` (`@WebMvcTest`): `ORGANIZER` 200 OK, `USER` 403, anonim 401 ve geçersiz IBAN/TCKN 400 testleri.

---

### Görev 6.3: Transactional Outbox Pattern & Kafka Producer (Dual-Write Güvenliği)
- [x] 1. **Bağımlılık & Flyway V11 Şema Güncellemesi:**
  - `pom.xml` içine `org.springframework.boot:spring-boot-starter-kafka` ve test kapsamında `org.springframework.kafka:spring-kafka-test` eklenmesi.
  - `V11__enhance_outbox_events_for_poller.sql`:
    - `outbox_events` tablosuna `priority INTEGER NOT NULL DEFAULT 0` (OTP gibi düşük gecikmeli olayların yoğun bilet satış trafiğinde Head-of-Line Blocking'e takılmaması için), `retry_count INTEGER NOT NULL DEFAULT 0`, `next_retry_at TIMESTAMP WITH TIME ZONE` (kısa süreli Kafka kesintilerinde exponential backoff ile kayıtların anında `FAILED` olmasını önlemek için), `last_error TEXT`, `processed_at TIMESTAMP WITH TIME ZONE` kolonlarının eklenmesi.
    - `idx_outbox_status_next_retry_priority_created_at` (`(status, next_retry_at, priority DESC, created_at ASC)`) composite indeksinin oluşturulması.
  - `OutboxEvent.java` ve `OutboxEventRepository` (`findReadyPendingEvents`: `WHERE status = 'PENDING' AND (next_retry_at IS NULL OR next_retry_at <= :now) ORDER BY priority DESC, created_at ASC`, `Pageable`) güncellemeleri.
- [x] 2. **Kafka Producer & Topic Konfigürasyonu (`KafkaConfig` & `KafkaEventProducerService`):**
  - `application.yaml`: `spring.kafka.bootstrap-servers` (`${KAFKA_BOOTSTRAP_SERVERS:localhost:9092}`), producer `acks=all`, `enable.idempotence=true`, `retries=3`.
  - `common.config.KafkaConfig`: `NewTopic` bean'leri (`ticket-purchased`, `ticket-refund-requested`, `ticket-refunded`, `auth-otp-requested`, `refund-surge-alert`, `payment-compensation-failed` ve bunların `.DLT` karşılıkları).
  - **Tip-Güvenli Event $\rightarrow$ Topic Eşlemesi (`OutboxEventType` / sabit harita):** Her `event_type` için hedef Kafka topic'i tip-güvenli olarak çözümlenir; bilinmeyen event tipi sessizce atlanmaz, fail-secure istisna fırlatılır.
  - **Standart Kafka Header Sözleşmesi:** `notification.kafka.KafkaEventProducerService` mesajı `KafkaTemplate<String, String>` + `ProducerRecord` / `MessageBuilder` üzerinden `aggregateId.toString()` partition key'i ve standart başlıklarla (`X-Outbox-Event-Id`, `X-Event-Type`) gönderir (domain JSON payload'ını kirletmeden 6.4/6.5 consumer idempotency sözleşmesini sağlar) ve broker onayını zaman aşımıyla senkron bekler.
- [x] 3. **Outbox Poller (`OutboxPublisherService`):**
  - `@Scheduled(fixedDelay = 3000)` + `DistributedLockService.tryLock("lock:scheduler:outbox-publisher", 0, 30_000)` leader-only dağıtık kilidi.
  - `Pageable` (`PageRequest.of(0, 100)`) ile zamanı gelmiş (`next_retry_at IS NULL OR next_retry_at <= NOW()`) `OutboxStatus.PENDING` kayıtlar öncelik sırasıyla (`priority DESC, createdAt ASC`) çekilir.
  - **Kayıt Bazlı Kısa Transaction İzolasyonu:** 100'lük batch tek `@Transactional` içinde dönmez; her kayıt Kafka'ya iletildikten sonra kendi bağımsız kısa transaction'ında (`TransactionTemplate` / `REQUIRES_NEW`) `status = SENT`, `processedAt = Instant.now()`, `nextRetryAt = null` güncellenir (50. kayıtta hata çıkması ilk 49'unu geri almaz / mükerrer gönderime yol açmaz).
  - **Exponential Backoff & Zehirli Mesaj Koruması:** Hata durumunda yine kayıt bazlı transaction'da `retryCount++`, `lastError` kaydedilir; `retryCount < 5` ise `nextRetryAt` üstel geri çekilme ile (`5s, 15s, 45s, 2dk, 5dk`) ileri atılır; `retryCount >= 5` ise zehirli kaydın kuyruğu tıkamasını önlemek için `OutboxStatus.FAILED` işaretlenir.
- [x] 4. **TDD Test Paketi:**
  - `OutboxPublisherServiceTest` (Unit): `PENDING` $\rightarrow$ `SENT`, `priority DESC` öncelik sıralaması, `nextRetryAt` geleceğe ayarlı kayıtların erken çekilmemesi, hata anında `retryCount` artışı ve exponential backoff (`nextRetryAt`) hesabı, 5. hatada `FAILED` geçişi, tekil kayıt hata izolasyonu, bilinmeyen event tipinde fail-secure davranış ve dağıtık kilit alınamadığında atlanma testleri.
  - `OutboxKafkaIntegrationTest` (`@EmbeddedKafka`): Outbox kaydının poller tarafından doğru Kafka konusuna doğru partition key ve `X-Outbox-Event-Id` / `X-Event-Type` header'ları ile iletildiğinin doğrulanması.

---

### Görev 6.4: Kafka Consumer, Retry & Dead Letter Queue (DLQ / DLT)
- [x] 1. **Consumer Hata Yönetimi, DLT İzolasyonu & `EmailSenderService` (DIP) Konfigürasyonu:**
  - `KafkaConfig`:
    - Standart `ConcurrentKafkaListenerContainerFactory` üzerinde `DefaultErrorHandler` + `DeadLetterPublishingRecoverer`:
      - `FixedBackOff(1000L, 2L)` (1 ilk deneme + 2 retry = toplam 3 deneme).
      - `addNotRetryableExceptions(JsonProcessingException.class, IllegalArgumentException.class)`: Bozuk JSON / geçersiz şema mesajları retry beklemeden anında `<topic>.DLT` konusuna yönlendirilir.
      - 3 deneme sonunda kurtarılamayan mesajlar otomatik olarak `<original-topic>.DLT` (örn. `ticket-purchased.DLT`) konusuna orijinal hata header'larıyla taşınır.
    - **Ayrı DLT Container Factory (`dltKafkaListenerContainerFactory`):** `DeadLetterConsumerService`'in varsayılan `DeadLetterPublishingRecoverer`'ı devralarak hata anında `<topic>.DLT.DLT` üretmesini / sonsuz döngüye girmesini önlemek için, recoverer içermeyen ve yalnızca yapısal hata loglayıp offset commit eden ayrı bir `ConcurrentKafkaListenerContainerFactory` bean'i tanımlanır.
  - **OCP/DIP Bildirim Soyutlaması (6.10 Refactor Önleme):** `notification.email.EmailSenderService` interface'i ve varsayılan `LoggingEmailSenderService` implementasyonu (`@ConditionalOnMissingBean(EmailSenderService.class)` veya profil/property tabanlı) bu görevde tanımlanır; 6.10'da `SmtpEmailSenderServiceImpl` eklendiğinde `NotificationConsumerService` hiç değiştirilmeden SMTP'ye geçer.
- [x] 2. **İki Aşamalı Idempotent Consumer & DLT Consumer (`NotificationConsumerService`, `DeadLetterConsumerService`):**
  - `NotificationConsumerService` (`groupId = "notification-consumer-group"`): Bildirim ve kritik finansal alarm konularını (`ticket-purchased`, `ticket-refunded`, `auth-otp-requested`, `refund-surge-alert`, `payment-compensation-failed`) dinler ve `EmailSenderService` arayüzü üzerinden iletir — `ticket-refund-requested` konusunu **dinlemez** (iade iş mantığı yalnızca 6.5 `RefundEventConsumer`'a aittir; sorumluluk ayrımı + Event Choreography). `payment-compensation-failed` mesajı geldiğinde kritik yapısal hata logu ve admin alarm akışı tetiklenir.
  - **İki Aşamalı Atomik Consumer-Group Bazlı Idempotency & Pod Crash Koruması:** At-least-once teslimat, rebalance ve **pod çökmesi (OOMKill/SIGKILL)** kaynaklı sessiz mesaj kaybını önlemek için `X-Outbox-Event-Id` header'ı okunur ve `kafka:processed:{consumerGroup}:{outboxEventId}` anahtarı iki aşamalı yönetilir:
    1. İşleme başlamadan önce kısa süreli atomik kilit konur: `SET NX EX 60` (değer: `"PROCESSING"`). Anahtar zaten varsa (`"PROCESSING"` veya `"DONE"`) mükerrer işleme atlanır.
    2. İşlem başarıyla tamamlandığında anahtar `SET EX 86400` (değer: `"DONE"`, TTL: 24 saat) olarak güncellenir.
    3. Hata fırlatıldığında (hem retryable hem de `.DLT` replay'inin bloklanmaması için not-retryable hatalarda) `catch` bloğunda anahtar `DEL` ile temizlenir. Pod `catch` çalışmadan çökse bile 60 sn sonra kilit düşerek güvenli yeniden işleme izin verir.
    4. Redis erişilemezse sessizce geçilmez; fail-secure exception fırlatılarak mesaj Kafka retry / `.DLT` akışına devredilir.
  - `DeadLetterConsumerService` (`containerFactory = "dltKafkaListenerContainerFactory"`): `*.DLT` konularını dinleyip `topic`, `partition`, `offset`, `exception-message` bilgilerini yapısal hata loguna düşürür (asla `.DLT.DLT` veya sonsuz retry döngüsüne girmez).
- [x] 3. **TDD Test Paketi:**
  - `KafkaDlqIntegrationTest` (`@EmbeddedKafka`):
    - Sürekli hata fırlatan mesajın 3 deneme sonunda `ticket-purchased.DLT` konusuna düştüğü ve `DeadLetterConsumerService` tarafından `dltKafkaListenerContainerFactory` ile yakalandığı (hata anında `"PROCESSING"` kilidinin temizlenip retry'ı engellemediği).
    - `JsonProcessingException` (not-retryable) durumunda beklemeden doğrudan `.DLT` konusuna yönlendirildiği ve Redis dedup anahtarının gelecekteki `.DLT` replay'ini engellemeyecek şekilde temizlendiği.
    - İki aşamalı Redis idempotency (`"PROCESSING"` [60s] $\rightarrow$ `"DONE"` [24h]): Aynı `X-Outbox-Event-Id` ile iki kez gelen mesajın aynı consumer grubunda yalnızca 1 kez işlendiği, farklı consumer gruplarının birbirini bloklamadığı ve Redis kesintisinde fail-secure retry/DLT tetiklendiği doğrulaması.
    - `payment-compensation-failed` mesajının tüketilip `EmailSenderService` / kritik alarm akışını tetiklediğinin doğrulanması.

---

### Görev 6.5a: Satın Alma Saga Orchestrator (Kısa Kilitli 3 Fazlı Satın Alma & Zombi `PENDING` Temizleyici)
- [x] 1. **Satın Alma Saga Orkestrasyonu (`OrderSagaOrchestrator`) & Enum Hazırlığı:**
  - **Enum Hazırlığı (6.5b/6.6/6.8 Bağımlılık Temizliği):** `TicketStatus` enum'ına `USED` (ve eksikse `REFUND_PENDING`, `REFUNDED`, `REFUND_FAILED`) durumları bu görevde eklenir; böylece 6.5b, 6.6 ve 6.8 geriye dönük bağımlı olmaz.
  - **Kritik Mimari Kural (Zero Lock/Tx Starvation):** Dış İyzico HTTP çağrısı (`charge` ve kompanzasyon `refund` dahil) boyunca **ne PostgreSQL `@Transactional` ne de Redisson `lock:seat:{seatId}` mutex'i açık tutulur**.
  - **Faz 1 — Rezervasyon, KYC, Komisyon, Hold Toleransı & `PENDING` Bilet (Kısa Mutex + Kısa Tx, ~20 ms):**
    - `DistributedLockService` ile `lock:seat:{seatId}` alınır.
    - `TicketPurchaseTransactionDelegate` içinde Stage 5.3 kuralları (Strict Hold-Before-Purchase, Lazy Expiration, IDOR kimlik el sıkışması, `PricingStrategy` dinamik fiyat, `@Version`) ve organizatör KYC (`organizer.subMerchantKey != null`, eksikse fail-secure `409 Conflict` / `ORGANIZER_KYC_REQUIRED`) doğrulanır.
    - **9:59 Sınır Yarışı Koruması (Payment Grace Window):** Faz 2 dış ödeme çağrısı sürerken `SeatLockExpirationScheduler`'ın koltuğu zamansız serbest bırakmasını önlemek için kalan hold süresi 2 dakikanın altındaysa `seat.lockExpiresAt` ve Redis `hold:seat:{seatId}` TTL'i `NOW() + 2 dk` olarak uzatılır.
    - `BigDecimal` kuruş hassasiyeti (`RoundingMode.HALF_UP`) ile %10 `platformCommission` ve %90 `organizerNetAmount` hesaplanıp `TicketStatus.PENDING` kaydı veritabanına yazılır (koltuk `LOCKED` kalır; Partial Unique Index aynı koltuğa ikinci `PENDING` bilet açılmasını DB seviyesinde de kilitler).
    - **Partial Unique Index Çakışma Eşlemesi:** Aynı koltuk için aktif `PENDING` bilet varken farklı bir `Idempotency-Key` ile gelen eşzamanlı satın alma denemesi `uk_tickets_active_seat` ihlaline (`DataIntegrityViolationException`) düştüğünde genel hata yerine anlamlı `409 Conflict` (`MessageType.TICKET_PURCHASE_IN_PROGRESS`) fırlatılır.
    - Transaction commit edilir ve Redisson mutex **hemen bırakılır**.
  - **Faz 2 — Dış Ödeme Çağrısı (Lock & Transaction Dışı):**
    - `PaymentService.charge(...)` çağrılır (`subMerchantKey`, `subMerchantPrice = organizerNetAmount` ve pod çökmesi sonrası İyzico mutabakat izlenebilirliği için deterministik `conversationId = ticket.id.toString()` bu aşamada iletilir); başarılı olursa `paymentTransId` ve `paymentItemTransId` alınır.
  - **Faz 3a — Finalizasyon, Kriptografik `qr_code_hash` & Kilit Yeniden Doğrulama (Kısa Mutex + Kısa Tx, ~20 ms):**
    - `lock:seat:{seatId}` yeniden alınır; kısa DB transaction'ında **koltuğun hâlâ aynı kullanıcıya `LOCKED` olduğu ve kilit süresinin dolmadığı doğrulanır** (Faz 2 sırasında expiration scheduler koltuğu serbest bıraktıysa veya başka kullanıcıya geçtiyse finalize edilmez, mutex ve DB tx hemen serbest bırakılarak Faz 3b otomatik `refund` kompanzasyonuna geçilir).
    - Doğrulama geçerse bilet `COMPLETED` (`paymentTransId`, `paymentItemTransId`, `PayoutStatus.HELD`, tahmin edilemez kriptografik 256-bit `SecureRandom` `qr_code_hash`) yapılır, koltuk State Pattern ile `LOCKED` $\rightarrow$ `SOLD` geçirilir (`lockedBy = null`, `lockExpiresAt = null`), aynı transaction içinde `OutboxEvent("TicketPurchasedEvent")` yazılır.
    - Commit sonrası `hold:seat:{seatId}` silinir ve mutex bırakılır.
  - **Faz 3b — Telafi / Rollback (Lock & Transaction Dışı Kompanzasyon):**
    - *Ödeme Başarısız:* Kısa mutex + Tx ile `PENDING` bilet `CANCELLED` yapılır (Partial Unique Index serbest kalır, koltuk kilit süresi geçmediyse kullanıcı yeniden deneyebilir).
    - *Ödeme Başarılı Ancak Faz 3a Kilit Düşmüş/Başkasına Geçmiş veya DB Finalize Çökmüş:* Hayalet çekimi önlemek için **Redisson mutex ve DB transaction tamamen bırakıldıktan sonra** dış HTTP **`PaymentService.refund(paymentTransId)`** kompanzasyonu tetiklenir; ardından kısa DB transaction'ında bilet `CANCELLED` işaretlenir. İade telafisi de başarısız olursa kritik alarm + `OutboxEvent("PaymentCompensationFailedEvent")` (`payment-compensation-failed` topiği) kaydı bırakılır.
- [x] 2. **Zombi `PENDING` Bilet Temizleyici (`StalePendingTicketScheduler` — Ghost Charge Korumalı):**
  - Faz 2 sırasında uygulama çökmesi (OOMKill / restart) sonucu sahipsiz kalan `PENDING` biletlerin `uk_tickets_active_seat` Partial Unique Index'ini sonsuza kadar bloke etmesini önlemek için leader-only dağıtık kilit (`lock:scheduler:stale-pending-tickets`) + pagination drift ve poison-pill kilitlenmesini önleyen **Keyset Pagination** (`WHERE status = 'PENDING' AND created_at < :cutoff AND id > :lastId ORDER BY id ASC`, `Limit.of(200)`) ile `created_at < NOW() - 15 dk` olan `PENDING` biletler `CANCELLED` statüsüne çekilir.
  - **Hayalet Çekim (Ghost Charge) Görünürlüğü:** Pod İyzico'dan `200 OK` alıp Faz 3a'dan hemen önce çökmüş olabileceği için yalnızca `log.error` bırakılmaz; her temizlenen zombi `PENDING` bilet için **aynı kısa transaction içinde** `ticketId` (`conversationId`) bilgisini içeren `OutboxEvent("PaymentCompensationFailedEvent")` admin mutabakat alarmı üretilir.
- [x] 3. **TDD Test Paketi:**
  - `OrderSagaOrchestratorTest` (Unit): Mutlu yol (Faz 1 KYC + %10/%90 komisyon + <2 dk kalan hold uzatma $\rightarrow$ mutex serbest $\rightarrow$ Faz 2 `subMerchantKey`/`subMerchantPrice`/`conversationId=ticketId` iletimi $\rightarrow$ Faz 3a kriptografik `qr_code_hash` + `OutboxEvent`), KYC'siz organizatör reddi (`409`), `uk_tickets_active_seat` çakışmasında `409 TICKET_PURCHASE_IN_PROGRESS`, ödeme reddi telafisi (`PENDING` $\rightarrow$ `CANCELLED`), Faz 2 sırasında kilit düşmesi/başkasına geçmesi ve Faz 3a DB hatasında **mutex/tx bırakıldıktan sonra** otomatik `PaymentService.refund` kompanzasyonu ve kompanzasyon hatasında `PaymentCompensationFailedEvent` yazımı.
  - `StalePendingTicketSchedulerTest`: Keyset pagination ile 15 dakikayı aşan zombi `PENDING` biletlerin `CANCELLED` yapılması + aynı transaction'da `PaymentCompensationFailedEvent` Outbox alarmı üretilmesi, yeni `PENDING` biletlerin korunması ve dağıtık kilit testi.
  - `TicketServicePurchaseTest` ve `TicketControllerTest` güncellemeleri.

---

### Görev 6.5b: Asenkron Bilet İade Akışı & Event Choreography (`POST /refund` & `RefundEventConsumer`)
- [x] 1. **Asenkron İade Başlatıcı (`POST /api/v1/tickets/{id}/refund`):**
  - `@Idempotent` koruması altında çalışan controller/servis ucu:
    - Yalnızca `TicketStatus.COMPLETED` ve **`payoutStatus == PayoutStatus.HELD`** (hakedişi organizatöre aktarılmış `APPROVED` biletler standart akışla iade edilemez) biletlerde (sahiplik/ADMIN geçerliyse) çalışır.
    - **Etkinlik Durumu & Tarih Kuralı:**
      - `EventStatus.PUBLISHED` etkinliklerde etkinlik henüz başlamamış olmalıdır (`event.date > NOW()`); başlamışsa `409 Conflict` reddi.
      - `EventStatus.CANCELLED` veya `EventStatus.SUSPENDED` etkinliklerde kullanıcı mağduriyetini önlemek adına etkinlik başlangıç tarihi şartı aranmaksızın iade talebi kabul edilir.
      - `EventStatus.COMPLETED` etkinliklerde standart iade `409 Conflict` ile reddedilir.
    - Doğrulamalar geçtiğinde bilet `TicketStatus.REFUND_PENDING` statüsüne çekilir ve aynı DB transaction'ında `OutboxEvent("TicketRefundRequestedEvent")` kaydedilir (istemciye hızlı `202 Accepted` / `200 OK` döner).
- [x] 2. **State Pattern Genişletmesi (Stage 4.1 Uyumu):**
  - `SoldSeatState` sınıfına kontrollü iade geçişi (`releaseForRefund`) eklenerek `SOLD` $\rightarrow$ `AVAILABLE` geçişi mevcut State Pattern bozulmadan domain seviyesinde güvenceye alınır.
- [x] 3. **Kafka Consumer Tarafı (`RefundEventConsumer`, `groupId = "refund-consumer-group"` — 6.4 Altyapısı Üzerinde):**
  - `ticket-refund-requested` mesajını `X-Outbox-Event-Id` header'ı üzerinden 6.4'ün iki aşamalı Redis idempotency'si (`"PROCESSING"` [60s] $\rightarrow$ `"DONE"` [24h]) + DB `status == REFUND_PENDING` çift korumasıyla tüketir ve deterministik `conversationId` ile `PaymentService.refund(...)` çağrısını yapar.
  - **Hata Ayrımı & Retry Idempotency:** `PaymentGatewayException` (5xx / ağ kesintisi) yakalanmadan fırlatılır (`"PROCESSING"` kilidi temizlenir ve 6.4 Kafka retry + `.DLT` mekanizması devreye girer). Ağ timeout'u sonrası retry sırasında İyzico'dan gelen "already refunded" yanıtı idempotent başarı kabul edilir (yanlışlıkla `REFUND_FAILED` yapılmaz). Gerçek `PaymentRejectedException` (4xx iş reddi) ise retry edilmeden yakalanıp bilet `TicketStatus.REFUND_FAILED` yapılır ve koltuk `SOLD` kalır (fail-secure).
  - **Başarı & Event Choreography:** Kısa DB transaction'ında bilet `TicketStatus.REFUNDED` & `PayoutStatus.REFUNDED` yapılır, koltuk `releaseForRefund` ile `SOLD` $\rightarrow$ `AVAILABLE` durumuna çekilir (Partial Unique Index serbest kalır), aynı transaction'da bildirim için `OutboxEvent("TicketRefundedEvent")` yazılır ve bayat `hold:seat:{seatId}` temizlenir.
- [x] 4. **TDD Test Paketi:**
  - `AsyncRefundFlowTest`: `REFUND_PENDING` + Outbox yazımı, `payoutStatus == APPROVED` biletin iadesinin reddi (`409`), `PUBLISHED` (başlamış/başlamamış), `CANCELLED`/`SUSPENDED` (tarih şartı olmadan izin) ve `COMPLETED` (`409` reddi) etkinlik kuralları, `RefundEventConsumer` başarıda `REFUNDED` + `SoldSeatState.releaseForRefund` (`SOLD -> AVAILABLE`) + `TicketRefundedEvent` Outbox yazımı, `PaymentGatewayException` durumunda fırlatma (retry), retry sırasında "already refunded" yanıtının idempotent başarı olarak işlenmesi, gerçek `PaymentRejectedException` durumunda doğrudan `REFUND_FAILED` bırakması.
  - `TicketControllerTest` refund ucu güncellemeleri.

---

### Görev 6.6: Otomatik Escrow Hakediş Motoru (Automated Payout Scheduler)
- [ ] 1. **Hakediş Servisi (`PayoutService` & `PayoutServiceImpl`):**
  - **Uygunluk Kriterleri (Fail-Secure):**
    - Etkinlik kesin olarak **`event.status IN ('PUBLISHED', 'COMPLETED')`** durumunda olmalıdır (`SUSPENDED`, `CANCELLED` veya `DRAFT` etkinliklerin hakedişi — `user.isPayoutFrozen == false` olsa bile — **asla** onaylanmaz).
    - Etkinlik `EventStatus.COMPLETED` veya bitiş tarihi `end_date + 48 saat < NOW()` (itiraz penceresi dolmuş).
    - Etkinlik üzerinde çözülmemiş (`PENDING`) fraud raporu yok (`EventReportRepository`).
    - Organizatör aktif (`!user.isSuspended && !user.isPayoutFrozen && user.subMerchantKey != null`).
    - Bilet `TicketStatus.COMPLETED` (veya `USED`) ve `PayoutStatus.HELD` durumunda.
  - **%10 Komisyon Doğrulaması, Retry Idempotency & Bilet Bazlı İzolasyon:**
    - 6.5a ödeme anında `BigDecimal` (`RoundingMode.HALF_UP`) ile hesaplanıp `tickets` tablosunda kalıcılaştırılan `platform_commission` (%10) ve `organizer_net_amount` (%90) değerleri doğrulanır (eski/boş kayıt varsa fail-safe hesaplanır).
    - Her bilet için `PaymentService.approveEscrow(ticket.paymentItemTransId)` çağrılır; **Retry Idempotency:** önceki denemede ağ timeout'u yaşanıp İyzico tarafında onay gerçekleştiyse, sonraki batch'te İyzico'dan dönen "already approved" yanıtı hata olarak değil idempotent başarı kabul edilir. Başarıda `PayoutStatus.APPROVED` ve `escrowApprovedAt = Instant.now()` ayrı kısa transaction (`REQUIRES_NEW`) ile kaydedilir (tekil ağ hatası batch'in geri kalanını bozmaz).
- [ ] 2. **Dağıtık Zamanlayıcı (`EscrowSettlementScheduler`):**
  - `@Scheduled(cron = "0 0 * * * *")` + `DistributedLockService.tryLock("lock:scheduler:escrow-settlement", 0, 120_000)` leader-only kilidi ve pagination drift ile poison-pill kilitlenmesini önleyen **Keyset Pagination** (`WHERE t.id > :lastId ORDER BY t.id ASC`, `Limit.of(200)`) ile batch işleme.
- [ ] 3. **TDD Test Paketi:**
  - `PayoutServiceTest`: 48 saat dolmadan onaylanmama, `SUSPENDED`/`CANCELLED` etkinliğe ait biletlerin (`!isPayoutFrozen` olsa bile) kesinlikle onaylanmaması, açık fraud raporu veya `isPayoutFrozen` varken bloke kalma, %10 komisyon doğruluğu, `APPROVED` geçişi, ağ timeout'u sonrası "already approved" yanıtının idempotent başarı olarak işlenmesi, tekil hata izolasyonu ve keyset pagination ile sayfa kayması/poison-pill olmadan ilerleme.
  - `EscrowSettlementSchedulerTest`: Dağıtık kilit alındığında / alınamadığında davranış testi.

---

### Görev 6.7: İade Dalgası (Refund Surge) ve Anomali Tespit Motoru
- [ ] 1. **Anomali Tespit Servisi (`RefundAnomalyService` & `RefundAnomalyDetectorScheduler`):**
  - `@Scheduled(cron = "0 */5 * * * *")` + `DistributedLockService.tryLock("lock:scheduler:refund-anomaly", 0, 60_000)` leader-only kilidi.
  - **Anti-False-Positive, Anti-Spam & Multi-Event Kapsama Kuralı:**
    - Sorgu yalnızca aktif (`event.status = 'PUBLISHED'`) etkinlikleri tarar. Zaten `SUSPENDED` yapılmış bir etkinlik bir daha taranmadığı için sonsuz admin alarm spam'i oluşmaz; ayrıca `!organizer.isPayoutFrozen` filtresi konulmadığı için bir etkinliği nedeniyle hakedişi dondurulmuş organizatörün satışa açık kalan diğer `PUBLISHED` etkinliklerinde de iade dalgası çıkarsa kör noktada kalmadan yakalanıp `SUSPENDED` edilir.
    - **Net Payda Tanımı:** `totalSoldTickets` yalnızca gerçekten satılmış biletleri (`COMPLETED`, `USED`, `REFUND_PENDING`, `REFUNDED`, `REFUND_FAILED`) kapsar; ödeme başarısızlığıyla `CANCELLED` olmuş veya `PENDING` biletler paydaya dahil edilmez.
    - Minimum satış hacmi (`totalSoldTickets >= 10`) sağlanmalı ve iade oranı `(REFUND_PENDING + REFUNDED) / totalSoldTickets >= 0.20` (%20+) olmalıdır.
  - **Otomatik Devre Kesici (Auto-Freeze) Aksiyonları (Organizatör vs. Etkinlik Kapsamı):**
    1. Organizatörün `user.setPayoutFrozen(true)` yapılması (*Bilinçli kapsam ayrımı:* organizatörün diğer masum etkinliklerinin satışı durdurulmaz, ancak admin incelemesi bitene kadar organizatörün tüm etkinliklerindeki hakediş transferleri 6.6'da `!isPayoutFrozen` filtresiyle bekletilir).
    2. Anomali tespit edilen etkinliğe ait `PayoutStatus.HELD` biletlerin toplu olarak `PayoutStatus.FROZEN` statüsüne çekilmesi.
    3. **DDD & Cache Sınırı:** İlgili etkinliğin `SUSPENDED` statüsüne alınması ve `events` Redis önbelleğinin temizlenmesi doğrudan `EventRepository`/`CacheManager` yerine `EventService` üzerinden gerçekleştirilir.
    4. Aynı transaction içinde `OutboxEvent("RefundSurgeAlertEvent")` yazılarak Kafka (6.3/6.4) üzerinden Admin alarmı tetiklenir.
- [ ] 2. **Yeni Etkinlik Açma Kilidi & Admin Yönetim / Unfreeze Ucu:**
  - `EventServiceImpl.createEvent`: `organizer.isPayoutFrozen() == true` ise fail-secure `BaseException(MessageType.ORGANIZER_PAYOUT_FROZEN, HttpStatus.FORBIDDEN)` fırlatılır.
  - `PATCH /api/v1/users/{id}/payout-freeze` (`@PreAuthorize("hasRole('ADMIN')")`): Admin incelemesi sonrası organizatörün payout blokesini yönetir; bloke kaldırıldığında (`isPayoutFrozen = false`, opsiyonel `releaseFrozenTickets = true` parametresiyle) incelemesi onaylanan ilgili `PayoutStatus.FROZEN` biletlerin `PayoutStatus.HELD` statüsüne geri alınarak 6.6 Escrow hakediş akışına yeniden dahil edilmesini destekler.
- [ ] 3. **TDD Test Paketi:**
  - `RefundAnomalyServiceTest`: %20 altı iadede aksiyon yok, düşük hacimde (`< 10`) false-positive koruması, `PENDING`/`CANCELLED` biletlerin paydaya dahil edilmediği doğrulaması, $\ge 20\%$ iade dalgasında `isPayoutFrozen = true`, `PayoutStatus.FROZEN`, `EventService` üzerinden `SUSPENDED` ve `OutboxEvent` kaydı; zaten `SUSPENDED` etkinlikte ikinci taramada tekrar alarm üretilmediği (anti-spam), ancak aynı dondurulmuş organizatörün başka bir `PUBLISHED` etkinliğinde yeni iade dalgası çıkarsa onun da yakalandığı (multi-event) ve admin unfreeze sonrası `FROZEN -> HELD` dönüşümü doğrulamaları.
  - `EventServiceCreateFrozenTest`: `isPayoutFrozen = true` organizatörün yeni etkinlik açma denemesinde 403 Forbidden doğrulaması.
  - `RefundAnomalyDetectorSchedulerTest`: Dağıtık kilit kontrolü.

---

### Görev 6.8: QR Kod, PDF Bilet Üretim Motoru & Turnike Giriş Kontrolü
- [ ] 1. **Bağımlılıklar & İndeks Kontrolü:**
  - `pom.xml` içine `com.google.zxing:core`, `com.google.zxing:javase` ve `com.github.librepdf:openpdf` eklenmesi (`TicketStatus.USED` 6.5a'da eklenmiş olarak hazırdır).
  - **Turnike Sorgu Performansı (Flyway V12 — Gerekirse):** `tickets(qr_code_hash)` üzerinde indeks yoksa `WHERE qr_code_hash IS NOT NULL` koşullu partial unique index (`uk_tickets_qr_code_hash`) eklenerek 50.000+ bilette full table scan engellenir.
- [ ] 2. **QR Kod & PDF Servisleri:**
  - `notification.qrcode.QrCodeGeneratorService`: 6.5a'da bilet finalizasyonunda üretilen `qr_code_hash` değerinden ZXing `QRCodeWriter` ile `byte[]` PNG üretimi (gerekirse yeni hash üretimi için yardımcı metot).
  - `notification.pdf.PdfTicketGeneratorService`: OpenPDF ile katılımcı, etkinlik, mekan, koltuk, fiyat ve gömülü QR kod görselini içeren `byte[]` PDF dökümanı üretimi.
- [ ] 3. **REST API Uçları, Rate Limit & `GlobalResponseHandler` Uyumu:**
  - `GET /api/v1/tickets/{id}/pdf`:
    - `@PreAuthorize("hasRole('ADMIN') or @securityService.isTicketOwner(#id)")`
    - CPU-yoğun PDF üretimine karşı `RateLimitFilter` `TIER_2` kotası kapsamına alınır.
    - Yalnızca `COMPLETED` veya `USED` biletler için PDF üretilir (`PENDING`/`CANCELLED`/`REFUNDED` $\rightarrow$ `409 Conflict`).
    - `Content-Type: application/pdf`, `Content-Disposition: attachment; filename="ticket-{id}.pdf"`.
    - **`GlobalResponseHandler` Güvencesi:** `byte[]` / `Resource` dönüş tiplerinin `ControllerResponse<T>` JSON sarmalayıcısına girmeden ham PDF olarak dönmesi doğrulanır.
  - `POST /api/v1/tickets/validate-qr`:
    - DTO: `QrValidationRequestDto` (`@NotBlank String qrCodeHash`, `@NotNull UUID eventId`), `QrValidationResponseDto`.
    - `@PreAuthorize("hasRole('ADMIN') or @securityService.isEventOrganizer(#request.eventId)")`
    - **Etkinlik Durumu & Atomik Çift Giriş Koruması:** Etkinliğin `SUSPENDED` veya `CANCELLED` olmadığı doğrulanır (iptal/askıya alınmış etkinliğe giriş fail-secure `409 Conflict` / `EVENT_NOT_ACTIVE_FOR_ENTRY` ile reddedilir). Ardından koşullu DB güncellemesi (`WHERE qrCodeHash = :hash AND eventId = :eventId AND status = 'COMPLETED'`) ile aynı QR'ın iki turnikede eşzamanlı okutulması engellenir; kullanılmış bilette `409 Conflict` (`TICKET_ALREADY_USED`), geçersiz/iptal/yanlış etkinlik biletinde fail-secure `400`/`404` dönülür.
- [ ] 4. **TDD Test Paketi:**
  - `QrCodeGeneratorServiceTest` & `PdfTicketGeneratorServiceTest`: PNG decode round-trip ve `%PDF-` magic header doğrulaması.
  - `TicketQrValidationTest`: İlk okutmada `COMPLETED` $\rightarrow$ `USED`, ikinci okutmada 409, `SUSPENDED`/`CANCELLED` etkinliğe ait bilette 409 reddi, başka etkinlik bileti reddi ve RBAC 403 testleri.
  - `TicketPdfControllerTest` (`@WebMvcTest`): `application/pdf` ham `byte[]` yanıtının JSON'a sarılmadığının doğrulaması.

---

### Görev 6.9: GraphQL Katmanı (Salon Krokisi & Esnek Sorgulama)
- [ ] 1. **Bağımlılık & Yapısal Şema Tanımı:**
  - `pom.xml` içine `org.springframework.boot:spring-boot-starter-graphql` ve test kapsamında `org.springframework.graphql:spring-graphql-test` eklenmesi.
  - `src/main/resources/graphql/schema.graphqls`:
    - `venueSeatMap(venueId: ID!, block: String): VenueSeatMap`: MongoDB salon krokisini tek bir ham `layoutJson` string'i olarak değil, **yapısal alt tiplerle** (`blocks`, `sections`, `rows` veya opsiyonel `block` filtresi) sunarak over-fetching'i gerçekten önleyen seçici alan sorgusu (`MongoVenueSeatMap` `layout_json` yapısının ve `DataInitializer` verisinin bu şemayla uyumlu olduğu doğrulanır).
    - `eventSeats(eventId: ID!, status: SeatStatus, block: String, page: Int = 0, size: Int = 100): SeatSummaryPage!` (50.000 koltuklu etkinliklerde bellek/ağ taşmasını önlemek için zorunlu sayfalama ve servis katmanında maks. `size <= 500` üst sınırı).
  - `spring.graphql.graphiql.enabled=false` (varsayılan kapalı, yalnızca `dev` profilinde açık).
- [ ] 2. **Resolver, Güvenlik & Hata Yönetimi:**
  - `graphql.resolver.VenueSeatMapGraphQLResolver`: DIP uyumlu olarak yalnızca `VenueSeatMapService` ve `SeatService` arayüzlerini kullanır.
  - `SecurityConfig`: `/graphql` endpoint'inin JWT filtre zinciri ve `@PreAuthorize` ile korunması.
  - `graphql.exception.GraphQlExceptionResolver` (`DataFetcherExceptionResolverAdapter`): Yalnızca `BaseException` hatalarını değil, Spring Security `AccessDeniedException` ve `AuthenticationException` istisnalarını da stack trace sızdırmadan standart GraphQL error classifications (`FORBIDDEN`, `UNAUTHORIZED`) ve extensions (`code`, `httpStatus`) formatına çevirir.
- [ ] 3. **TDD Test Paketi:**
  - `VenueSeatMapGraphQLResolverTest` (`@GraphQlTest`): Yapısal `venueSeatMap` seçici alan / `block` filtresi sorgusu, olmayan mekan için `NOT_FOUND` GraphQL error extension, sayfalanmış/filtreli `eventSeats` (maks. `size` sınırı dahil) ve `AccessDeniedException` / `AuthenticationException` fail-secure `FORBIDDEN` / `UNAUTHORIZED` eşleme doğrulaması.

---

### Görev 6.10: Asenkron E-posta Bildirimleri ve 2FA Korumalı Şifre Yönetimi
- [ ] 1. **SMTP E-posta İmplementasyonu (OCP/DIP) & OTP Kafka Hijyeni:**
  - `pom.xml` içine `org.springframework.boot:spring-boot-starter-mail` eklenmesi.
  - `.env.example` ve `application.yaml` içine SMTP değişkenleri (`MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`) eklenmesi (hardcoded şifre yok).
  - 6.4'te tanımlanan `notification.email.EmailSenderService` (DIP) arayüzüne `SmtpEmailSenderServiceImpl` implementasyonunun eklenmesi (`NotificationConsumerService` refactor edilmeden `LoggingEmailSenderService` yerine devreye girer; `dev` profili için log-only / MailHog desteği korunur).
  - `NotificationConsumerService` üzerinden `TicketPurchasedEvent`, `TicketRefundedEvent`, `AuthOtpRequestedEvent`, `RefundSurgeAlertEvent` ve `PaymentCompensationFailedEvent` için asenkron e-posta / kritik alarm gönderimi.
  - **Head-of-Line Blocking Koruması, Outbox Maskeleme & Kısa Kafka Retention:** `AuthOtpRequestedEvent` Outbox kayıtları yüksek öncelikle (`priority = 10`) yazılarak yoğun bilet satış trafiğinde 5 dakikalık OTP e-postalarının gecikmesi önlenir; `OutboxPublisherService` içine hassas olay kontrolü (`isSensitive`) eklenerek kayıt `SENT` işaretlendiğinde düz metin OTP'nin DB geçmişinde kalmaması için `payload_json` alanı `"[REDACTED]"` olarak maskelenir; ayrıca `KafkaConfig` içinde `auth-otp-requested` topic'ine kısa `retention.ms=600000` (10 dk) tanımlanarak OTP'nin Kafka log'unda 7 gün düz metin kalması engellenir.
- [ ] 2. **Redis OTP Servisi & Brute-Force / Spam Koruması (`OtpService`):**
  - `auth.service.OtpService` ve `RedisOtpServiceImpl`:
    - `SecureRandom` ile 6 haneli OTP üretimi; Redis'te (`otp:{purpose}:{email}`, TTL: 300 sn) **SHA-256 hash** olarak saklanır (asla düz metin değil).
    - **E-posta Bazlı Resend Cooldown:** Tier 3 IP bazlı Rate Limit'e ek olarak aynı e-posta adresine 60 saniye içinde tekrar OTP gönderilmesini engelleyen `otp:cooldown:{purpose}:{email}` (TTL: 60 sn) koruması uygulanır.
    - Yanlış denemelerde `otp:attempts:{purpose}:{email}` sayacı artırılır; 5. başarısız denemede OTP anında silinir ve `BaseException(OTP_MAX_ATTEMPTS_EXCEEDED)` fırlatılır.
    - Başarılı doğrulamada OTP tek kullanımlık olarak silinir.
- [ ] 3. **Şifre Yönetimi Uçları & Global Oturum İptali:**
  - `POST /api/v1/auth/change-password/otp` (`@PreAuthorize("isAuthenticated()")`): Aktif kullanıcıya OTP olayını Outbox/Kafka üzerinden tetikler.
  - `PATCH /api/v1/auth/change-password` (`@PreAuthorize("isAuthenticated()")`): `currentPassword`, `newPassword`, `otpCode` doğrulanır $\rightarrow$ BCrypt güncellemesi $\rightarrow$ Stage 5.6 `tokenBlacklistService.revokeAllUserTokens(email)`.
  - `POST /api/v1/auth/forgot-password`: **User Enumeration Koruması** — kayıtlı olmayan e-postada bile aynı `200 OK` yanıtını döner, yalnızca kayıtlı kullanıcı için arka planda OTP üretir.
  - `POST /api/v1/auth/reset-password`: `email`, `otpCode`, `newPassword` doğrulanır $\rightarrow$ şifre güncellenir $\rightarrow$ `tokenBlacklistService.revokeAllUserTokens(email)`.
  - `RateLimitFilter` `TIER_3_CRITICAL` listesine bu 4 auth ucunun eklenmesi.
- [ ] 4. **TDD Test Paketi:**
  - `OtpServiceTest`: SHA-256 hash saklama, tek kullanımlık doğrulama, TTL süresi aşımı, 60 sn e-posta bazlı resend cooldown ve 5 yanlış denemede iptal.
  - `AuthPasswordManagementTest` (Unit & MockMvc): `change-password` (yanlış şifre, yanlış OTP, başarılı + `revokeAllUserTokens`), `forgot-password` user enumeration koruması, `reset-password`, `AuthOtpRequestedEvent` `SENT` sonrası payload `"[REDACTED]"` maskelemesi ve Tier 3 Rate Limit doğrulaması.

---

## 3. Katı TDD ve Definition of Done (Aşama 6)
Aşama 6'nın tamamlanmış sayılması için aşağıdaki kriterlerin tümü sağlanmalıdır:
1. `PaymentClient` / `SubMerchantClient` arayüzleri `iyzico.mode=live|mock` DIP geçişini desteklemeli; WireMock testlerinde 4xx hatalarının retry edilmediği, 5xx kesintilerinde programatik Resilience4j CircuitBreaker + Fallback ile fail-secure `503 Service Unavailable` dönüldüğü doğrulanmalıdır.
2. `.env.example` içinde tüm İyzico ve SMTP değişkenleri belgelenmeli; kodda ve config'de hardcoded kimlik bilgisi bırakılmamalıdır.
3. Flyway V10 (`users` KVKK tokenization + `tickets` escrow/`platform_commission`/`organizer_net_amount` + `uk_tickets_active_seat` Partial Unique Index) ve V11 (`outbox_events` `priority`, `next_retry_at` ve poller alanları) göçleri sorunsuz çalışmalı; iptal/iade edilmiş koltukların yeniden satılabildiği `@DataJpaTest` ile doğrulanmalıdır.
4. `OutboxPublisherService` zamanı gelmiş mesajları öncelik sırasıyla (`priority DESC, created_at ASC`), kayıt bazlı kısa transaction izolasyonu, exponential backoff (`next_retry_at`), tip-güvenli topic eşlemesi ve standart Kafka Header'ları (`X-Outbox-Event-Id`, `X-Event-Type`) ile `acks=all` + `enable.idempotence=true` ayarlı Kafka'ya aktarmalı; `DefaultErrorHandler` kalıcı hataları 3 deneme sonunda (serileştirme hatalarını anında) `.DLT` konusuna yönlendirmeli; `DeadLetterConsumerService` ayrı `dltKafkaListenerContainerFactory` üzerinden çalışmalı; `NotificationConsumerService` `EmailSenderService` (DIP) ile iki aşamalı atomik Redis idempotency (`"PROCESSING"` [60s] $\rightarrow$ `"DONE"` [24h], hata anında `DEL`, Redis kesintisinde fail-secure retry/DLT) ve `payment-compensation-failed` tüketimini sağlamalıdır.
5. `OrderSagaOrchestrator` (6.5a) dış İyzico çağrısı (`charge` ve kompanzasyon `refund` dahil) sırasında ne DB transaction'ını ne de Redisson mutex'ini açık tutmalı; Faz 1'de KYC, %10/%90 komisyon hesabı, <2 dk hold tolerans uzatması ve `uk_tickets_active_seat` çakışmasında `409 TICKET_PURCHASE_IN_PROGRESS` eşlemesini yapıp Faz 2'ye `subMerchantKey`/`subMerchantPrice`/`conversationId=ticketId` iletmeli; Faz 3a'da kriptografik `qr_code_hash` üretimi ve kilit yeniden doğrulaması yapmalı (kilit düşmüşse veya DB hatasında mutex/tx bırakıldıktan sonra otomatik refund kompanzasyonu); `StalePendingTicketScheduler` **Keyset Pagination** ile zombi `PENDING` biletleri temizleyip aynı transaction içinde `PaymentCompensationFailedEvent` Outbox mutabakat alarmı üretmelidir.
6. Asenkron iade akışı (6.5b) `payoutStatus == HELD` şartını ve etkinlik durum kurallarını (`PUBLISHED` başlama öncesi; `CANCELLED`/`SUSPENDED` tarih şartı olmadan; `COMPLETED` reddi) doğrulamalı; `RefundEventConsumer` `PaymentGatewayException`/`PaymentRejectedException` ayrımı ile "already refunded" idempotency'sini yöneterek `REFUNDED` (`SoldSeatState.releaseForRefund` + `TicketRefundedEvent`) veya `REFUND_FAILED` sonucuna ulaşmalıdır.
7. `EscrowSettlementScheduler` (6.6) ve `RefundAnomalyDetectorScheduler` (6.7) leader-only dağıtık kilit ile çalışmalı; escrow batch işleme **Keyset Pagination** kullanmalı, kesin olarak `event.status IN ('PUBLISHED', 'COMPLETED')` şartını aramalı (`SUSPENDED`/`CANCELLED` asla ödenmemeli) ve `approveEscrow` retry'larında "already approved" yanıtını idempotent başarı kabul etmelidir. Anomali taraması yalnızca aktif (`event.status = 'PUBLISHED'`) etkinlikleri ve gerçekten satılmış bilet paydasını (`PENDING`/`CANCELLED` hariç) inceleyerek hem alarm spam'ini önlemeli hem de dondurulmuş organizatörün diğer `PUBLISHED` etkinliklerini kör noktada bırakmamalı; %20+ (min hacim $\ge 10$) iade dalgasında otomatik `isPayoutFrozen`, `PayoutStatus.FROZEN`, `EventService` üzerinden `SUSPENDED` + cache evict ve Outbox alarmı tetiklemeli; admin unfreeze sonrası `FROZEN -> HELD` dönüşümünü desteklemelidir.
8. `GET /api/v1/tickets/{id}/pdf` `TIER_2` Rate Limit korumasıyla ham `byte[]` PDF akışını `GlobalResponseHandler` tarafından bozulmadan dönmeli; `tickets(qr_code_hash)` partial unique index ile `POST /api/v1/tickets/validate-qr` `SUSPENDED`/`CANCELLED` etkinlikleri reddetmeli ve çift okutmayı atomik olarak engelleyip `409 Conflict` (`TICKET_ALREADY_USED`) üretmelidir.
9. `VenueSeatMapGraphQLResolver` salon krokisini yapısal alanlar (`blocks`/`sections`/`rows`, `block` filtresi) ile over-fetching olmadan ve `eventSeats` sorgusunu sayfalanmış/üst limitli sunmalı; `GraphQlExceptionResolver` `BaseException` ile `AccessDeniedException`/`AuthenticationException` hatalarını fail-secure uzantılarla dönmelidir.
10. 2FA OTP korumalı şifre değişikliği ve şifre sıfırlama akışları brute-force / 60 sn resend cooldown / user-enumeration korumalı çalışmalı, `AuthOtpRequestedEvent` `SENT` sonrası Outbox payload'ı `"[REDACTED]"` maskelenmeli, `auth-otp-requested` Kafka topic'i kısa `retention.ms=600000` (10 dk) ile yapılandırılmalı ve işlem sonrası `TokenBlacklistService.revokeAllUserTokens` ile tüm aktif oturumlar sonlandırılmalıdır.
11. `./mvnw clean test` komutu **0 hata, 0 başarısızlık** ile tamamlanmalıdır.
