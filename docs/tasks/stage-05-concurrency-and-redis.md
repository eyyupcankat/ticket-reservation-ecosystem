# Aşama 5: Yüksek Eşzamanlılık, Redis Dağıtık Kilit, Idempotency ve Hız Sınırlandırma (Concurrency, Redisson, Idempotency & Rate Limiting)

## 1. Amaç ve Kapsam
Bu aşamada:
1. **Redisson ve Dağıtık Kilit (Distributed Lock):** Popüler etkinlik bilet satışlarında (örneğin 50.000 kişinin aynı anda aynı koltuğa tıklaması) JVM sınırlarını aşan dağıtık ortamlarda çift rezervasyonu (Double-Booking) engellemek için Redis tabanlı `RedissonClient` ve generic `DistributedLockService` kurulacaktır.
2. **Koltuk Rezervasyon Motoru & 10 Dakikalık Geçici Kilit (Seat Hold Lock Engine, Lazy Expiration & Auto-Release):**
   - **İki Kademeli Kilit Stratejisi (Two-Tier Lock Architecture):**
     - *Kısa Süreli Mutex (`lock:seat:{seatId}`):* Anlık yarışları engellemek için kritik bölgeyi koruyan 2-3 saniyelik dağıtık kilit (`DistributedLockService`).
     - *Uzun Süreli Rezervasyon Kilidi (`hold:seat:{seatId}`):* Kullanıcı ödeme ekranına geçtiğinde 10 dakika (600 saniye TTL) boyunca koltuğu rezerve eden iş kilidi.
   - **Tembel Süre Aşımı Denetimi (Lazy Expiration Check):** Poller'ın periyodik çalışmasını beklemeden, bir koltuk `LOCKED` durumunda olsa dahi `lock_expires_at < NOW()` ise milisaniye hassasiyetinde kilidi düşürüp anında yeni kullanıcıya sunan sıfır gecikmeli kilit kontrolü.
   - **Tek Sorumluluk İlkesi (SRP):** Koltuk kilit ve rezervasyon iş mantıklarının `SeatServiceImpl` yerine bağımsız `SeatLockService` altında izole edilmesi.
   - **Dual-Defense Scheduler:** Vazgeçilen veya ödeme yapılmayan koltukların `@Scheduled` çöp toplayıcı poller ile veritabanı ve Redis'ten otomatik serbest bırakılması.
3. **Bilet Satın Alma - Kilit El Sıkışması ve Derinlemesine Savunma (Purchase Handshake & Defense-in-Depth Concurrency):** 
   - `TicketServiceImpl.purchaseTicket` metodundaki `LOCKED` engeli revize edilecek; koltuğu 10 dakikalığına kilitleyen kullanıcının satın alma işlemine izin verilirken (`LOCKED` $\rightarrow$ `SOLD`), başka bir kullanıcının veya kilit süresi dolmuş isteklerin fail-secure olarak `409 Conflict` alması sağlanacaktır.
   - **Derinlemesine Savunma (Defense-in-Depth):** Satın alma işlemi sırasında da `lock:seat:{seatId}` dağıtık kilidi alınarak eşzamanlı istekler sıraya dizilecek; `seats` tablosundaki `@Version` alanı ise ağ bölünmesi veya kilit aşımı durumlarında veritabanı seviyesindeki **son savunma hattı** olarak `OptimisticLockException` $\rightarrow$ `409 Conflict` (`CONCURRENCY_OPTIMISTIC_LOCK`) üretecektir.
4. **AOP Tabanlı Idempotency Motoru (@Idempotent & Replay Defense):** Satın alma (`/purchase`) ve iade (`/refund`) gibi finansal işlemlerde ağ kopması veya çift tıklama kaynaklı mükerrer çekim/bilet basımını önlemek için HTTP header'ından (`Idempotency-Key`) beslenen Redis tabanlı AOP Idempotency Aspect'i geliştirilecektir.
5. **Redisson Tabanlı Kademeli Hız Sınırlandırma (Tiered Rate Limiter with RRateLimiter):** API uç noktalarını DoS saldırılarına ve kaba kuvvet (brute-force) girişimlerine karşı korumak adına Redisson'un yerleşik Token Bucket algoritması (`RRateLimiter`) ile kademeli hız sınırlaması (Tier 1: 120 req/dk, Tier 2: 10 req/dk, Tier 3: 10 sn'de 5 req) kurgulanacak ve kota aşıldığında `429 Too Many Requests` + `X-Rate-Limit-Retry-After-Seconds` dönülecektir.
6. **Redis Token Blacklist & Güvenli Oturum Kapatma (Logout Flow & Zombie Token Prevention):** JWT stateless yapısının en büyük zaafı olan "Token iptal edilememe" problemi; `POST /api/v1/auth/logout` ucu ile kullanıcının Access Token'ının kalan ömrü kadar Redis kara listeye alınması ve Refresh Token'ının veritabanından silinmesiyle çözülecektir.
7. **Katı TDD ve Definition of Done:** Çoklu iş parçacığı (Multi-threading / `ExecutorService`), kilit yarışları (Race Condition), TTL zaman aşımı, Idempotency ve AOP testleri eksiksiz yazılacak; `./mvnw clean test` sıfır hata ile geçmeden hiçbir alt görev tamamlandı sayılmayacaktır.

---

## 2. Alt Görevler (Sub-tasks)

### Görev 5.1: Redisson Entegrasyonu ve Dağıtık Kilit Servisi (Distributed Lock Service)
- [x] 1. **Bağımlılık ve Konfigürasyon:**
  - `pom.xml` dosyasına `redisson` bağımlılığının eklenmesi.
  - `application.yaml` ve `.env.example` içine Redis bağlantı ayarlarının (`spring.data.redis.host`, `port`, `password`) tanımlanması.
  - `config.RedissonConfig`: Single-node Redis (`localhost:6379`) için `RedissonClient` bean tanımı.
- [x] 2. **Dağıtık Kilit Arayüzü ve Servisi:**
  - `common.lock.DistributedLockService` interface'i:
    - `boolean tryLock(String lockKey, long waitTimeMs, long leaseTimeMs)`
    - `void unlock(String lockKey)`
    - `<T> T executeWithLock(String lockKey, long waitTimeMs, long leaseTimeMs, Supplier<T> task)`
  - `DistributedLockServiceImpl`:
    - `RLock lock = redissonClient.getLock(lockKey)` üzerinden yeniden girilebilir / adil kilit (fair lock / reentrant lock) yönetimi.
    - Parametre doğrulaması (`INVALID_LOCK_PARAMETER`), kilit zaman aşımında `BaseException(DISTRIBUTED_LOCK_ACQUISITION_FAILED)`, thread kesintisinde `BaseException(DISTRIBUTED_LOCK_INTERRUPTED)` ve yetkisiz kilit bırakmada `BaseException(DISTRIBUTED_LOCK_RELEASE_FAILED)` fırlatılması.
    - `finally` bloğunda `lock.isHeldByCurrentThread()` kontrolüyle fail-secure kilit bırakma.
- [x] 3. **TDD Test Paketi:**
  - `DistributedLockServiceTest` (Unit / Mockito): Kilit alma, bırakma, zaman aşımında hata fırlatma senaryoları.
  - `DistributedLockIntegrationTest`: Gerçek Redis konteyneri üzerinde `ExecutorService` ile 10 farklı thread'in aynı anahtarı (`lockKey`) almaya çalıştığı ve yalnızca 1 thread'in kilidi alabildiğinin entegrasyon testi.

---

### Görev 5.2: Koltuk Rezervasyon Motoru, 10 Dakikalık Geçici Kilit & Asenkron Kilit Açıcı (Seat Hold Lock Engine & Auto-Release)
- [x] 1. **Veritabanı Şema Güncellemesi (Flyway V9):**
  - `V9__add_seat_lock_fields.sql`:
    - `seats` tablosuna `locked_by` (UUID REFERENCES users(id)) ve `lock_expires_at` (TIMESTAMP WITH TIME ZONE) kolonlarının eklenmesi.
    - Zaman aşımı sorgularını optimize etmek için `idx_seats_status_lock_expires` composite indeksinin tanımlanması.
  - `Seat.java` varlığına `lockedBy` ve `lockExpiresAt` alanlarının eklenmesi; `isLockExpired()` domain doğrulama metodunun eklenmesi.
- [x] 2. **Koltuk Rezervasyon Servisi ve Ucu (SeatLockService & Hold Lock):**
  - **Tek Sorumluluk İlkesi (SRP):** `SeatServiceImpl` salt okuma/sorgu servisi olarak korunacak; tüm kilit ve rezervasyon operasyonları `seat.service.SeatLockService` ve `SeatLockServiceImpl` altında izole edilecektir.
  - `POST /api/v1/seats/{id}/lock`:
    - Kullanıcı salon krokisinde koltuğu seçip ödeme adımına geçtiğinde çağrılır.
    - **1. Kademe (Short-Term Mutex):** `DistributedLockService` ile koltuk ID'si anlık yarışlara karşı kilitlenir (`lock:seat:{seatId}`).
    - **Tembel Süre Aşımı Denetimi (Lazy Expiration Check):**
      - Koltuk `LOCKED` statüsünde olsa bile `seat.isLockExpired()` (`lockExpiresAt < Instant.now()`) ise arka plan poller'ı beklenmez. Kilit otomatik düşürülür (`releaseLock()`), koltuk `AVAILABLE` durumuna çekilir ve yeni kullanıcı adına işleme devam edilir (Sıfır gecikmeli gerçek zamanlılık).
    - Koltuğun statüsü `AVAILABLE` olmalıdır (değilse `SEAT_NOT_ELIGIBLE_FOR_LOCK` - 400).
    - Koltuk State Pattern ile `LOCKED` statüsüne geçirilir; `locked_by = currentUserId`, `lock_expires_at = NOW() + 10 dakika` olarak veritabanına kaydedilir.
    - **2. Kademe (Long-Term Business Lock):** Redis'e `hold:seat:{seatId}` anahtarı, `currentUserId` değeri ve 10 dakikalık TTL (600 saniye) ile yazılır.
- [x] 3. **Koltuk Kilit Açma (Manuel Unlock & Dual-Defense Asenkron Scheduler):**
  - `POST /api/v1/seats/{id}/unlock`:
    - `SeatLockService` üzerinden `DistributedLockService` mutex'i ile korunur.
    - Kullanıcı ödeme sayfasından vazgeçip geri döndüğünde kilidi serbest bırakır (`LOCKED` $\rightarrow$ `AVAILABLE`, `locked_by = null`, `lock_expires_at = null`, Redis key silinir).
    - Yalnızca koltuğu kilitleyen kullanıcı (`lockedBy == currentUserId`) veya `ADMIN` kilidi manuel açabilir (Sahiplik denetimi - 403 Forbidden).
  - `SeatLockExpirationScheduler`:
    - `@Scheduled(cron = "0 * * * * *")` (Her dakika periyodik çalışan çöp toplayıcı poller):
    - Veritabanında `status = 'LOCKED' AND lock_expires_at < CURRENT_TIMESTAMP` olan süresi dolmuş kilitleri toplu olarak sorgular.
    - Bulunan koltukları State Pattern ile `releaseLock()` çağırarak `AVAILABLE` statüsüne döndürür, `lockedBy` ve `lockExpiresAt` alanlarını temizler.
    - Redis'te kalan anahtar varsa temizler ve güvenlik günlüğüne `INFO: Seat lock expired and released for seat=[id]` logu düşer.
- [x] 4. **TDD Test Paketi:**
  - `SeatLockServiceTest`: Normal kilitleme, lazy expiration ile süresi dolmuş koltuğun yeni kullanıcıya tahsisi, manuel unlock, yetkisiz unlock denemesi (403), uygun olmayan koltuk kilitleme (400) senaryoları.
  - `SeatLockControllerTest` (WebMvcTest): 200 OK, 400 Bad Request, 409 Conflict, 403 Forbidden durumları.
  - `SeatLockExpirationSchedulerTest`: Zaman aşımına uğrayan kilitlerin taranıp başarıyla açılmasının simülasyonu.
  - `SeatLockConcurrencyIntegrationTest`: Çoklu iş parçacığı (`ExecutorService`) ile aynı anda aynı koltuğu kilitlemeye çalışan isteklerden yalnızca 1'inin kilidi alabildiğinin Redis entegrasyon testi.

---

### Görev 5.3: Bilet Satın Alma - Kilit El Sıkışması ve Derinlemesine Savunma (Purchase Handshake & Defense-in-Depth Concurrency)
- [ ] 1. **Bilet Satın Alma - Kilit Doğrulama ve El Sıkışması (Handshake):**
  - `TicketServiceImpl.purchaseTicket` metoduna `DistributedLockService` mutex'i (`lock:seat:{seatId}`) entegre edilerek satın alma anındaki yarışlar engellenir.
  - Koltuk kilit doğrulama kuralları:
    - Koltuk `AVAILABLE` ise: Doğrudan satın almaya izin verilir.
    - Koltuk `LOCKED` ise:
      - Süre aşımı denetimi: `seat.isLockExpired()` ise kilit süresi dolmuş kabul edilip fail-secure `409 Conflict` (`SEAT_LOCK_EXPIRED`) fırlatılır.
      - Sahiplik denetimi: Koltuğu kilitleyen kullanıcı (`seat.getLockedBy()` ve Redis `hold:seat:{seatId}`) ile satın alma isteğini atan `requestDto.getUserId()` aynı mı kontrol edilir.
      - **Aynı kullanıcı ise (Handshake Onaylandı):** Kilit onaylanır, koltuk State Pattern ile `LOCKED` $\rightarrow$ `SOLD` yapılır, `lockedBy` ve `lockExpiresAt` temizlenir, Redis `hold:seat:{seatId}` silinir ve bilet basılır.
      - **Farklı kullanıcı ise:** Fail-secure `409 Conflict` (`SEAT_ALREADY_RESERVED_BY_OTHER`) fırlatılır.
- [ ] 2. **Optimistic Locking Güvencesi ve Son Savunma Hattı (@Version):**
  - `Seat.java` varlığındaki `@Version private Long version;` alanının Hibernate `WHERE id = ? AND version = ?` sorgusu ile son savunma hattı (Defense-in-Depth) olarak çalışması.
  - Olası bir Redis kesintisi, ağ gecikmesi veya kilit aşımı durumunda dağıtık kilit katmanı aşılsa dahi veritabanı seviyesinde `OptimisticLockException` fırlatılır.
  - `GlobalExceptionHandler`:
    - `ObjectOptimisticLockingFailureException` veya `OptimisticLockException` yakalandığında `MessageType.CONCURRENCY_OPTIMISTIC_LOCK` (`4004`, HTTP 409 Conflict) standart hata formatına dönüştürülmesi.
- [ ] 3. **Eşzamanlı Çift İstek (Race Condition) Entegrasyon Testleri:**
  - `TicketPurchaseConcurrencyIntegrationTest` (`@SpringBootTest`):
    - İki bağımsız iş parçacığı (`CompletableFuture` / `CountDownLatch`), aynı anda aynı koltuğu satın almaya çalışır.
    - Tam olarak 1 işlemin başarıyla sonuçlandığı (`201 Created`),
    - Diğer işlemin ise `409 Conflict` aldığı, veritabanında asla mükerrer bilet üretilmediği ve versiyonun tutarlı arttığı doğrulanır.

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

### Görev 5.5: Redisson Tabanlı Kademeli Hız Sınırlandırma (Tiered Rate Limiter with Redisson RRateLimiter)
- [ ] 1. **Rate Limiting Mimarisi & Redisson RRateLimiter:**
  - Ekstra harici kütüphane bağımlılığı olmaksızın Redisson'un yerleşik `RRateLimiter` (Token Bucket) motorunun kullanılması.
  - `common.ratelimit.RateLimitTier` enum:
    - `TIER_1_GENERAL`: 120 istek / dakika (Genel GET sorguları)
    - `TIER_2_MUTATION`: 10 istek / dakika (Event/Venue oluşturma, profil güncelleme)
    - `TIER_3_CRITICAL`: 10 saniyede en fazla 5 istek (Login, Purchase, Lock)
- [ ] 2. **Filter Katmanı ve Hata Yönetimi:**
  - `RateLimitFilter` (`OncePerRequestFilter`):
    - İstek yapan kullanıcının kimliği (Authenticated ise `email`/`userId`, Anonim ise `Client IP`) üzerinden dinamik kova (`bucket:ratelimit:{tier}:{id}`) oluşturulması.
    - Kova jetonu bittiğinde yanıt başlıklarına `X-Rate-Limit-Retry-After-Seconds` eklenmesi ve `BaseException(TOO_MANY_REQUESTS)` (`1012`, HTTP 429) dönülmesi.
- [ ] 3. **TDD Test Paketi:**
  - `RateLimiterTest` (Unit / Mockito): Kota aşımında 429 fırlatılması ve header doğrulaması.
  - `RateLimitIntegrationTest`: Bir istemcinin belirlenen kotayı aştığı anda 429 aldığı ve TTL süresi dolduktan sonra tekrar istek atabildiğinin testi.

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
2. Koltuk 10 dakika kilitlendikten sonra süresi dolunca `SeatLockExpirationScheduler` ile otomatik `AVAILABLE` statüsüne geri dönmelidir.
3. Kilitli bir koltuk yalnızca o koltuğu kilitleyen kullanıcı tarafından satın alınabilmeli (`LOCKED` $\rightarrow$ `SOLD`), başka kullanıcılar `409 Conflict` almalıdır.
4. `@Version` ile aynı koltuğa aynı anda gelen iki işlemden yalnızca biri başarılı olmalı, diğeri `409 Conflict` (`CONCURRENCY_OPTIMISTIC_LOCK`) almalıdır.
5. `@Idempotent` anotasyonu aynı `Idempotency-Key` ile gelen mükerrer istekleri engellemeli ve ikinci kez bilet basmamalıdır.
6. Aşırı istek gönderen istemcilere HTTP 429 Too Many Requests ve `X-Rate-Limit-Retry-After-Seconds` başlığı dönülmelidir.
7. Logout yapılmış JWT token'lar ile hiçbir API ucu çağrılamamalıdır (Zombie Token Koruması).
8. `./mvnw clean test` komutu **0 hata, 0 başarısızlık** ile tamamlanmalıdır.
