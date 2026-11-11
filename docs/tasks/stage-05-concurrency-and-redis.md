# Aşama 5: Yüksek Eşzamanlılık, Redis Dağıtık Kilit, Idempotency ve Hız Sınırlandırma (Concurrency, Redisson, Idempotency & Rate Limiting)

## 1. Amaç ve Kapsam
Bu aşamada:
1. **Redisson ve Dağıtık Kilit (Distributed Lock):** Popüler etkinlik bilet satışlarında (örneğin 50.000 kişinin aynı saniyede aynı koltuğa tıklaması) JVM sınırlarını aşan dağıtık ortamlarda çift rezervasyonu (Double-Booking) engellemek için Redis tabanlı `RedissonClient` ve `DistributedLockService` kurulacaktır.
2. **10 Dakikalık Koltuk Kilitleme & TTL (Seat Lock Engine & Auto-Release):** Kullanıcı ödeme aşamasına geçtiğinde koltuk veritabanında `LOCKED` statüsüne alınacak, Redis üzerinde 10 dakikalık TTL (Time-To-Live) ile kilitlenecek; ödeme tamamlanmaz veya zaman aşımına uğrarsa koltuk asenkron scheduler/listener mekanizmasıyla otomatik olarak tekrar `AVAILABLE` statüsüne döndürülecektir.
3. **Optimistic Locking (@Version):** `seats` tablosundaki `@Version` alanı aktif şekilde kullanılarak, dağıtık kilit katmanını aşabilecek donanım/ağ istisnalarında veritabanı seviyesinde `OptimisticLockException` yakalanacak ve fail-secure olarak `409 Conflict` (CONCURRENCY_OPTIMISTIC_LOCK) fırlatılacaktır.
4. **AOP Tabanlı Idempotency Motoru (@Idempotent):** Satın alma (`/purchase`) ve iade (`/refund`) gibi finansal işlemlerde ağ kopması veya çift tıklama kaynaklı mükerrer bilet/çekim riskini önlemek için HTTP header'ından (`Idempotency-Key`) beslenen Redis tabanlı Idempotency AOP Aspect'i geliştirilecektir.
5. **Kademeli Hız Sınırlandırma (Tiered Rate Limiting):** API uç noktalarını DoS saldırılarına ve brute-force girişimlerine karşı korumak adına Redis tabanlı Token Bucket algoritmasıyla kademeli hız sınırlaması (Tier 1: 120 req/dk, Tier 2: 10 req/dk, Tier 3: 10 sn'de 5 req) kurgulanacak ve sınır aşıldığında `429 Too Many Requests` dönülecektir.
6. **Redis Token Blacklist & Güvenli Logout:** JWT stateless yapısının en büyük zaafı olan "Token iptal edilememe" problemi; `POST /api/v1/auth/logout` ucu ile kullanıcının Access Token'ının kalan ömrü kadar Redis kara listeye alınması ve Refresh Token'ının veritabanından silinmesiyle çözülecektir.
7. **Katı TDD ve Definition of Done:** Çoklu iş parçacığı (Multi-threading / `ExecutorService`), kilit yarışları (Race Condition), TTL zaman aşımı ve AOP testleri eksiksiz yazılacak; `./mvnw clean test` sıfır hata ile geçmeden hiçbir alt görev tamamlandı sayılmayacaktır.

---

## 2. Alt Görevler (Sub-tasks)

### Görev 5.1: Redisson Entegrasyonu ve Dağıtık Kilit Servisi (Distributed Lock Service)
- [ ] 1. **Bağımlılık ve Konfigürasyon:**
  - `pom.xml` dosyasına `redisson-spring-boot-starter` bağımlılığının eklenmesi.
  - `application.yaml` içine Redis bağlantı ayarları (`spring.data.redis.host`, `port`, `password`).
  - `config.RedisConfig` / `RedissonConfig`: Single-node Redis (`localhost:6379`) için `RedissonClient` bean tanımı.
- [ ] 2. **Dağıtık Kilit Arayüzü ve Servisi:**
  - `common.lock.DistributedLockService` interface'i:
    - `boolean tryLock(String lockKey, long waitTimeMs, long leaseTimeMs)`
    - `void unlock(String lockKey)`
    - `<T> T executeWithLock(String lockKey, long waitTimeMs, long leaseTimeMs, Supplier<T> task)`
  - `DistributedLockServiceImpl`:
    - `RLock lock = redissonClient.getLock(lockKey)` üzerinden adil kilit (fair lock) / reentrant lock kullanımı.
    - Kilit alınamazsa `BaseException(CONCURRENCY_OPTIMISTIC_LOCK)` veya `BaseException(SEAT_NOT_ELIGIBLE_FOR_LOCK)` fırlatılması.
    - `finally` bloğunda `lock.isHeldByCurrentThread()` kontrolüyle güvenli kilit bırakma.
- [ ] 3. **TDD Test Paketi:**
  - `DistributedLockServiceTest` (Unit / Mockito): Kilit alma, bırakma, zaman aşımında hata fırlatma senaryoları.
  - `DistributedLockIntegrationTest`: Gerçek Redis konteyneri üzerinde `ExecutorService` ile 10 farklı thread'in aynı anahtarı (`lockKey`) almaya çalıştığı ve yalnızca 1 thread'in kilidi alabildiğinin entegrasyon testi.

---

### Görev 5.2: Redis TTL & 10 Dakikalık Koltuk Kilitleme ve Asenkron Kilit Açıcı (Seat Lock Engine & Auto-Release)
- [ ] 1. **Koltuk Geçici Kilitleme Ucu & Servisi:**
  - `POST /api/v1/seats/{id}/lock`:
    - Kullanıcı ödeme sayfasına girdiğinde çağrılır.
    - `DistributedLockService` ile koltuk ID'si kilitlenir (`lock:seat:{seatId}`).
    - Koltuğun statüsü `AVAILABLE` olmalıdır (değilse `SEAT_NOT_ELIGIBLE_FOR_LOCK` - 400).
    - Koltuk State Pattern ile `LOCKED` statüsüne geçirilir ve veritabanına kaydedilir.
    - Redis'e `seat:reservation:{seatId}` anahtarı, `userId` değeri ve 10 dakikalık TTL (600 saniye) ile yazılır.
- [ ] 2. **Koltuk Kilit Açma (Manuel & Asenkron Otomatik TTL):**
  - `POST /api/v1/seats/{id}/unlock`:
    - Kullanıcı ödeme sayfasından vazgeçip geri dönerse kilidi manuel bırakır (`LOCKED` $\rightarrow$ `AVAILABLE`).
  - `SeatLockExpirationScheduler`:
    - Redis Keyspace Notifications (`__keyevent@*__:expired`) veya 1 dakikalık periyotlarla çalışan Spring `@Scheduled` poller:
    - Redis'teki kilit süresi dolmuş (`TTL expired`) ama hala veritabanında `LOCKED` kalan koltukları tarar.
    - Koltukları State Pattern ile `releaseLock()` çağırarak `AVAILABLE` yapar.
    - Güvenlik günlüğüne `INFO: Seat lock expired and released for seat=[id]` logu düşer.
- [ ] 3. **TDD Test Paketi:**
  - `SeatLockServiceTest`: Koltuğun 10 dakikalık kilide alınması ve süresi dolunca `AVAILABLE`'a geri dönmesi.
  - `SeatLockControllerTest` (WebMvcTest): 200 OK, 400 Bad Request, 409 Conflict.
  - `SeatLockExpirationSchedulerTest`: Zaman aşımına uğrayan kilitlerin taranıp başarıyla açılmasının simülasyonu.

---

### Görev 5.3: Optimistic Locking ve Veritabanı Race Condition Koruması (@Version & Concurrency Handling)
- [ ] 1. **Optimistic Locking Altyapısı:**
  - `Seat.java` varlığında `@Version private Long version;` alanının teyidi.
  - `TicketServiceImpl.purchaseTicket` metodunda:
    - Bilet satın alma anında koltuk `SOLD` yapılırken Hibernate'in oluşturduğu SQL'in `WHERE id = ? AND version = ?` ürettiğinin doğrulanması.
  - `GlobalExceptionHandler`:
    - `ObjectOptimisticLockingFailureException` veya `OptimisticLockException` yakalandığında:
    - `MessageType.CONCURRENCY_OPTIMISTIC_LOCK` (`4004`, HTTP 409 Conflict) standart hata formatına dönüştürülmesi.
- [ ] 2. **Eşzamanlı Çift Tıklama (Race Condition) Simülasyon Testi:**
  - `SeatOptimisticLockingIntegrationTest` (`@SpringBootTest`):
    - İki bağımsız iş parçacığı (`CompletableFuture` veya `CountDownLatch(2)`), aynı koltuk (`AVAILABLE`) için aynı anda `ticketService.purchaseTicket` çağırır.
    - Tam olarak 1 işlemin başarıyla sonuçlandığı (`201 Created` / `TicketStatus.COMPLETED`),
    - Diğer işlemin ise `OptimisticLockException` / `CONCURRENCY_OPTIMISTIC_LOCK` ile `409 Conflict` aldığı,
    - Veritabanında koltuğun versiyonunun 1 arttığı ve asla mükerrer bilet üretilmediği doğrulanır.

---

### Görev 5.4: AOP Tabanlı Idempotency Motoru (@Idempotent, Redis Token & Replay Defense)
- [ ] 1. **Özel Anotasyon ve Anahtar Stratejisi:**
  - `common.idempotency.annotation.Idempotent`:
    - `String key() default ""` (SpEL destekli veya Header bazlı)
    - `long expireTimeMs() default 120000` (2 dakika varsayılan TTL)
- [ ] 2. **AOP Aspect Implementasyonu (`IdempotencyAspect`):**
  - `@Aspect @Component IdempotencyAspect`:
    - HTTP Header'dan `Idempotency-Key` okunur (yoksa fail-secure: `BaseException(IDEMPOTENCY_KEY_REQUIRED)`).
    - Redis'te `idempotency:{key}` sorgulanır:
      1. Eğer durum `PROCESSING` ise: Çift tıklama / eşzamanlı tekrar isteği algılanır $\rightarrow$ `BaseException(IDEMPOTENT_REQUEST_IN_PROGRESS)` (HTTP 409 Conflict).
      2. Eğer durum `COMPLETED` ise: Daha önce tamamlanmış işlem cevabı Redis önbelleğinden doğrudan döner (Metot gövdesi tekrar çalıştırılmaz - Zero Execution).
      3. Eğer anahtar yoksa: Redis'e `PROCESSING` olarak yazılır (`SETNX`), hedef metot çalıştırılır, dönen yanıt `COMPLETED` olarak Redis'e kaydedilir.
- [ ] 3. **Finansal Uçlara Entegrasyon:**
  - `POST /api/v1/tickets` (Bilet Satın Alma) ve `POST /api/v1/tickets/{id}/refund` (Bilet İade) uçlarına `@Idempotent` eklenmesi.
- [ ] 4. **TDD Test Paketi:**
  - `IdempotencyAspectTest` (Unit Tests): İlk istekte metot icrası, ikinci istekte cache'ten dönme, `PROCESSING` durumunda 409 fırlatma.
  - `TicketPurchaseIdempotencyIntegrationTest`: Aynı `Idempotency-Key` ile art arda atılan 5 istekte karttan/veritabanından yalnızca 1 kez bilet kesildiğinin doğrulanması.

---

### Görev 5.5: Kademeli Rate Limiting (Tiered Rate Limiter with Redis & Token Bucket)
- [ ] 1. **Rate Limiting Mimarisi & Bucket4j / Redis:**
  - `pom.xml` içerisine `bucket4j-redis` veya Redisson tabanlı `RRateLimiter` entegrasyonu.
  - `common.ratelimit.RateLimitTier` enum:
    - `TIER_1_GENERAL`: 120 istek / dakika (Genel GET sorguları)
    - `TIER_2_MUTATION`: 10 istek / dakika (Event/Venue oluşturma, profil güncelleme)
    - `TIER_3_CRITICAL`: 10 saniyede en fazla 5 istek (Login, Purchase, Lock)
- [ ] 2. **Interceptor / Filter Katmanı:**
  - `RateLimitInterceptor`:
    - İstek yapan kullanıcının kimliği (Authenticated ise `email`/`userId`, Anonim ise `Client IP`) üzerinden dinamik kova (`bucket:ratelimit:{tier}:{id}`) oluşturulması.
    - Kova jetonu bittiğinde yanıt başlıklarına `X-Rate-Limit-Retry-After-Seconds` eklenmesi ve `BaseException(TOO_MANY_REQUESTS)` (`1012`, HTTP 429) dönülmesi.
- [ ] 3. **TDD Test Paketi:**
  - `RateLimiterTest` (Unit / Mockito): Kota aşımında 429 fırlatılması.
  - `RateLimitIntegrationTest`: Bir kullanıcının belirlenen kota limitini aştığı anda 429 aldığı ve TTL süresi dolduktan sonra tekrar istek atabildiğinin testi.

---

### Görev 5.6: Redis Token Blacklist ve Güvenli Oturum Kapatma (Logout Flow & Zombie Token Prevention)
- [ ] 1. **Logout REST Ucu:**
  - `POST /api/v1/auth/logout`:
    - `@PreAuthorize("isAuthenticated()")`
    - İstekten gelen Bearer Access Token ayrıştırılır.
    - Token'ın kalan geçerlilik süresi (Expiration Date - Current Time) hesaplanır.
    - Redis'e `blacklist:token:{jti/token}` anahtarı ve kalan TTL ile eklenir.
    - Kullanıcının veritabanındaki Refresh Token'ı silinir / geçersiz kılınır.
- [ ] 2. **JwtAuthenticationFilter Entegrasyonu:**
  - Filtreye Redis token blacklist kontrolü eklenir:
    - Eğer token Redis kara listede mevcutsa, token imzası matematiksel olarak geçerli olsa dahi fail-secure:
    - İstek doğrudan `AuthEntryPointJwt` üzerinden `401 Unauthorized` (`1008` - INVALID_TOKEN / TOKEN_REVOKED) ile reddedilir.
- [ ] 3. **TDD Test Paketi:**
  - `AuthServiceLogoutTest`: Token'ın kara listeye alınması ve refresh token'ın iptal edilmesi.
  - `JwtAuthenticationFilterBlacklistTest`: Logout yapılmış bir token ile korumalı bir uca erişilmeye çalışıldığında 401 dönüldüğünün doğrulanması.

---

## 3. Katı TDD ve Definition of Done (Aşama 5)
Aşama 5'in tamamlanmış sayılması için aşağıdaki kriterlerin tümü sağlanmalıdır:
1. `DistributedLockService` çoklu thread yarışlarında (`Race Condition`) veri bütünlüğünü %100 korumalıdır.
2. Koltuk 10 dakika kilitlendikten sonra süresi dolunca otomatik `AVAILABLE` statüsüne geri dönmelidir.
3. `@Version` ile aynı koltuğa aynı anda gelen iki satın alma isteğinden yalnızca biri başarılı olmalı, diğeri `409 Conflict` almalıdır.
4. `@Idempotent` anotasyonu aynı `Idempotency-Key` ile gelen mükerrer istekleri engellemeli ve ikinci kez bilet basmamalıdır.
5. Aşırı istek gönderen istemcilere HTTP 429 Too Many Requests dönülmelidir.
6. Logout yapılmış JWT token'lar ile hiçbir API ucu çağrılamamalıdır (Zombie Token Koruması).
7. `./mvnw clean test` komutu **0 hata, 0 başarısızlık** ile tamamlanmalıdır.

