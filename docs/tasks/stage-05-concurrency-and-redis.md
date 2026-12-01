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
3. **Bilet Satın Alma - Kilit El Sıkışması, Katı Rezervasyon ve Derinlemesine Savunma (Strict Hold-Before-Purchase Handshake & Defense-in-Depth Concurrency):** 
   - **Katı Rezervasyon Modeli (Strict Hold-Before-Purchase):** Çift başlı süreçleri, ödeme anında koltuğun başkasına kaptırılmasını ve kullanıcı deneyimi tutarsızlıklarını sıfırlamak adına; bir koltuğun satın alınabilmesi için **ÖNCE kilitlenmiş (`LOCKED`) olması zorunlu** tutulacaktır. `AVAILABLE` koltuğa doğrudan satın alma denemeleri fail-secure olarak reddedilecektir (`SEAT_NOT_LOCKED_FOR_PURCHASE` - 400/409).
   - **Transaction-Lock Scope İzolasyonu (`TicketPurchaseTransactionDelegate`):** Spring `@Transactional` sınırının dağıtık kilit dışında kalması mimari anti-pattern'ini önlemek için; Redisson Mutex (`lock:seat:{seatId}`) DB transaction'ının DIŞINDA alınacak, transaction commit edilip Redis anahtarı silindikten sonra serbest bırakılacaktır.
   - **IDOR ve Güvenlik El Sıkışması (Security Handshake):** Yalnızca `seat.locked_by` ile `requestDto.userId` kontrolü yetmez; aktif JWT kullanıcısı (`securityService.getAuthenticatedUserId()`) ile bu kimlik eşleştirilerek yetkisiz kullanıcıların başkası adına bilet kesmesi (IDOR) engellenecektir (403 Forbidden).
   - **Tembel Süre Aşımı (Lazy Expiration):** Koltuk kilitli olsa dahi süresi dolmuşsa (`isLockExpired`) fail-secure `409 Conflict` (`SEAT_LOCK_EXPIRED`) üretilecektir.
   - **Derinlemesine Savunma (Defense-in-Depth):** Dağıtık kilit aşılsa dahi `seats` tablosundaki `@Version` alanı veritabanı seviyesindeki **son savunma hattı** olarak `OptimisticLockException` $\rightarrow$ `409 Conflict` (`CONCURRENCY_OPTIMISTIC_LOCK`) üretecektir.
4. **AOP Tabanlı Idempotency Motoru (@Idempotent & Replay Defense):** Satın alma (`/purchase`) ve iade (`/refund`) gibi finansal işlemlerde ağ kopması veya çift tıklama kaynaklı mükerrer çekim/bilet basımını önlemek için HTTP header'ından (`Idempotency-Key`) beslenen; kullanıcı/endpoint kapsamlı, payload hash doğrulamalı ve hata durumunda otomatik temizlenen Redis tabanlı AOP Idempotency Aspect'i geliştirilecektir.
5. **Redisson Tabanlı Kademeli Hız Sınırlandırma (Tiered Rate Limiter with RRateLimiter):** API uç noktalarını DoS saldırılarına ve kaba kuvvet (brute-force) girişimlerine karşı korumak adına Redisson'un yerleşik Token Bucket algoritması (`RRateLimiter`) ile kademeli hız sınırlaması (Tier 1: 120 req/dk, Tier 2: 10 req/dk, Tier 3: 10 sn'de 5 req) kurgulanacak; `JwtAuthenticationFilter` sonrasında çalışan `RateLimitFilter` ile kota aşıldığında `HandlerExceptionResolver` üzerinden `429 Too Many Requests` + `X-Rate-Limit-Retry-After-Seconds` dönülecektir.
6. **Redis Token Blacklist & Güvenli Oturum Kapatma (Logout Flow & Zombie Token Prevention):** JWT stateless yapısının en büyük zaafı olan "Token iptal edilememe" problemi; `POST /api/v1/auth/logout` ucu ile kullanıcının Access Token'ının `jti` (JWT ID) kimliğinin kalan ömrü kadar Redis kara listeye alınması ve Refresh Token'ının veritabanından silinmesiyle çözülecektir.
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

### Görev 5.3: Bilet Satın Alma - Kilit El Sıkışması, Katı Rezervasyon ve Derinlemesine Savunma (Purchase Handshake & Defense-in-Depth Concurrency)
- [x] 1. **Mimari İzolasyon & Transaction-Lock Scope (TicketPurchaseTransactionDelegate):**
  - Spring `@Transactional` sınırının dağıtık kilit dışında kalması mimari anti-pattern'ini önlemek için `ticket.service.TicketPurchaseTransactionDelegate` izole bileşeni oluşturulur.
  - `TicketServiceImpl.purchaseTicket` orkestrasyonu:
    - Redisson Mutex (`lock:seat:{seatId}`) `DistributedLockService` ile alınır.
    - `ticketPurchaseTransactionDelegate.executePurchaseTransaction(...)` çağrılarak `@Transactional` sınırında DB işlemleri yapılır.
    - İşlem commit edildikten sonra Redis'teki `hold:seat:{seatId}` anahtarı silinir.
    - `finally` bloğunda Redisson Mutex serbest bırakılır (Fail-Secure).
- [x] 2. **Katı Rezervasyon Modeli ve Güvenlik El Sıkışması (Strict Hold-Before-Purchase & Security Handshake):**
  - **Katı Kural (Hold-Before-Purchase):**
    - Koltuk `AVAILABLE` ise: Doğrudan satın alma kesinlikle YASAKTIR. Fail-secure `400 Bad Request` / `409 Conflict` (`SEAT_NOT_LOCKED_FOR_PURCHASE` / `4010`) fırlatılır. Kullanıcının önce `POST /api/v1/seats/{id}/lock` adımını tamamlaması şarttır.
    - Koltuk `SOLD` veya `BLOCKED` ise: Fail-secure `409 Conflict` (`SEAT_ALREADY_RESERVED`).
  - **Koltuk `LOCKED` Durumunda Çok Katmanlı Doğrulama:**
    - *Tembel Süre Aşımı (Lazy Expiration):* `seat.isLockExpired()` kontrolü yapılır; 10 dakikalık süre dolmuşsa arka plan poller'ı beklenmez, anında `409 Conflict` (`SEAT_LOCK_EXPIRED`) fırlatılır.
    - *IDOR ve Güvenlik Denetimi (Security Handshake):*
      1. Koltuğu rezerve eden kullanıcı (`seat.getLockedBy()`) ile satın alma isteğindeki `requestDto.getUserId()` aynı mı?
      2. Aktif oturum açmış JWT kullanıcısı (`securityService.getAuthenticatedUserId()`) bu `userId` ile eşleşiyor mu (veya `Role.ADMIN` mi)?
      - Herhangi biri eşleşmezse: Fail-secure `403 Forbidden` (`ACCESS_DENIED`) veya `409 Conflict` (`SEAT_ALREADY_RESERVED_BY_OTHER`).
    - *El Sıkışması Onayı (Handshake Accepted):*
      - Koltuk State Pattern ile `LOCKED` $\rightarrow$ `SOLD` yapılır.
      - `lockedBy` ve `lockExpiresAt` temizlenir (`null`).
      - Bilet basılır (`TicketStatus.COMPLETED`).
- [x] 3. **Optimistic Locking Güvencesi ve Son Savunma Hattı (@Version):**
  - `Seat.java` varlığındaki `@Version private Long version;` alanının Hibernate `WHERE id = ? AND version = ?` sorgusu ile son savunma hattı (Defense-in-Depth) olarak çalışması.
  - Olası bir Redis kesintisi, ağ gecikmesi veya kilit aşımı durumunda dağıtık kilit katmanı aşılsa dahi veritabanı seviyesinde `OptimisticLockException` fırlatılır.
  - `GlobalExceptionHandler`:
    - `ObjectOptimisticLockingFailureException` veya `OptimisticLockException` yakalandığında `MessageType.CONCURRENCY_OPTIMISTIC_LOCK` (`4004`, HTTP 409 Conflict) standart hata formatına dönüştürülmesi.
- [x] 4. **TDD Test Paketi:**
  - `TicketServicePurchaseTest` (Unit Tests):
    - Katı rezervasyon kuralı: AVAILABLE koltuğa doğrudan satın alma denemesinde `SEAT_NOT_LOCKED_FOR_PURCHASE` (400) doğrulaması.
    - Süresi dolmuş kilitte (`isLockExpired`) `SEAT_LOCK_EXPIRED` (409) doğrulaması.
    - Başkasının kilitlediği koltukta `SEAT_ALREADY_RESERVED_BY_OTHER` (409) doğrulaması.
    - Farklı JWT kullanıcısıyla başkası adına bilet kesme denemesinde (IDOR) `ACCESS_DENIED` (403) doğrulaması.
    - Başarılı el sıkışması (`LOCKED` $\rightarrow$ `SOLD`), kilit alanlarının temizlenmesi, Redis key silinmesi ve bilet üretimi doğrulaması.
  - `TicketControllerTest` (WebMvcTest): 201 Created, 400 Bad Request, 403 Forbidden, 409 Conflict durumlarının controller seviyesinde testi.
  - `TicketPurchaseConcurrencyIntegrationTest` (`@SpringBootTest`):
    - İki bağımsız iş parçacığı (`CompletableFuture` / `CountDownLatch`), aynı anda aynı koltuğu satın almaya çalışır.
    - Tam olarak 1 işlemin başarıyla sonuçlandığı (`201 Created`),
    - Diğer işlemin ise `409 Conflict` aldığı, veritabanında asla mükerrer bilet üretilmediği ve versiyonun tutarlı arttığı doğrulanır.

---

### Görev 5.4: AOP Tabanlı Idempotency Motoru (@Idempotent, Redis Token & Replay Defense)
- [ ] 1. **Bağımlılık ve Özel Anotasyon:**
  - `pom.xml` dosyasına `spring-boot-starter-aop` bağımlılığının eklenmesi.
  - `common.idempotency.annotation.Idempotent`:
    - `String key() default ""` (SpEL destekli veya Header bazlı)
    - `long expireTimeMs() default 120000` (2 dakika varsayılan TTL)
- [ ] 2. **AOP Aspect Implementasyonu (`IdempotencyAspect`):**
  - `@Aspect @Component IdempotencyAspect`:
    - HTTP Header'dan `Idempotency-Key` okunur (yoksa fail-secure: `BaseException(IDEMPOTENCY_KEY_REQUIRED)`).
    - **Kullanıcı & Endpoint İzolasyonu (IDOR & Çakışma Önleme):** Redis anahtarı yalnızca header değerinden değil, kimlik ve hedef uç kapsamından üretilir:
      `idempotency:{userId}:{httpMethod}:{requestUri}:{idempotencyKey}`
    - **Payload Fingerprinting (SHA-256 Hash):** İstek gövdesinin / metot argümanlarının SHA-256 özeti hesaplanır ve Redis kaydında saklanır.
    - **JSON Serileştirme (`RBucket<String>` + `ObjectMapper`):** Controller dönüş DTO'ları (`TicketResponseDto` vb.) `GlobalResponseHandler` tarafından `ControllerResponse` içine sarılmadan önce Aspect tarafından `ObjectMapper` ile JSON string olarak Redis'e yazılır; cache hit durumunda hedef tipe deserialize edilerek döndürülür (Redisson codec uyumsuzluklarına karşı tam güvence).
    - Redis'te `idempotency:{scopedKey}` sorgulanır:
      1. Eğer durum `PROCESSING` ise: Çift tıklama / eşzamanlı tekrar isteği algılanır $\rightarrow$ `BaseException(IDEMPOTENT_REQUEST_IN_PROGRESS)` (HTTP 409 Conflict).
      2. Eğer durum `COMPLETED` ise:
         - Önce saklanan payload SHA-256 hash'i ile gelen isteğin hash'i karşılaştırılır; uyuşmuyorsa fail-secure `BaseException(IDEMPOTENCY_PAYLOAD_MISMATCH)` (HTTP 400/422) fırlatılır.
         - Eşleşiyorsa daha önce tamamlanmış işlem cevabı Redis önbelleğinden deserialize edilip doğrudan döner (Metot gövdesi tekrar çalıştırılmaz - Zero Execution).
      3. Eğer anahtar yoksa: Redis'e `PROCESSING` durumu + payload hash'i ile atomik olarak yazılır (`trySet` / `SETNX`), hedef metot çalıştırılır, dönen yanıt `COMPLETED` olarak Redis'e kaydedilir.
    - **Fail-Safe Hata Temizliği (`catch (Throwable ex)`):** Hedef metot çalışırken herhangi bir exception (örn. `409 SEAT_LOCK_EXPIRED` veya `400`) fırlatılırsa Redis'teki `PROCESSING` kaydı anında silinir ve hata yukarı fırlatılır (istemcinin aynı anahtarla yeniden deneyebilmesi için kilit takılı kalmaz).
- [ ] 3. **Finansal Uçlara Entegrasyon:**
  - `POST /api/v1/tickets` (Bilet Satın Alma) ve `POST /api/v1/tickets/{id}/refund` (Bilet İade) uçlarına `@Idempotent` eklenmesi.
- [x] 4. **TDD Test Paketi:**
  - `IdempotencyAspectTest` (Unit Tests): İlk istekte metot icrası, ikinci istekte JSON cache'ten dönme, `PROCESSING` durumunda 409 fırlatma, farklı payload ile aynı key geldiğinde `IDEMPOTENCY_PAYLOAD_MISMATCH` fırlatma, metot exception fırlattığında `PROCESSING` kilidinin temizlenmesi.
  - `TicketPurchaseIdempotencyIntegrationTest`: Aynı `Idempotency-Key` ile art arda atılan 5 istekte karttan/veritabanından yalnızca 1 kez bilet kesildiğinin ve farklı kullanıcıların aynı key'i kullanmasının birbirini etkilemediğinin doğrulanması.

---

### Görev 5.5: Redisson Tabanlı Kademeli Hız Sınırlandırma (Tiered Rate Limiter with Redisson RRateLimiter)
- [ ] 1. **Rate Limiting Mimarisi & Redisson RRateLimiter:**
  - Ekstra harici kütüphane bağımlılığı olmaksızın Redisson'un yerleşik `RRateLimiter` (Token Bucket) motorunun kullanılması.
  - `common.ratelimit.RateLimitTier` enum:
    - `TIER_1_GENERAL`: 120 istek / dakika (Genel GET sorguları)
    - `TIER_2_MUTATION`: 10 istek / dakika (Event/Venue oluşturma, profil güncelleme)
    - `TIER_3_CRITICAL`: 10 saniyede en fazla 5 istek (Login, Purchase, Lock)
  - **Tier Eşleştirme Kural Haritası:** Gelen isteğin HTTP metodu ve URI desenine göre (`RequestMatcher` / path+method kural tablosu) hangi `RateLimitTier` kovasına gireceği deterministik olarak belirlenir.
- [ ] 2. **Filter Katmanı, Zincir Sırası ve Hata Yönetimi:**
  - `RateLimitFilter` (`OncePerRequestFilter`):
    - **Security Filter Zinciri Sırası:** `SecurityConfig` içinde **`JwtAuthenticationFilter`'dan SONRA** konumlandırılır. Böylece kimliği doğrulanmış kullanıcılar için `SecurityContextHolder` dolu olur ve kova (`bucket:ratelimit:{tier}:{id}`) Authenticated kullanıcıya (`email`/`userId`), anonim istekler için ise `Client IP` üzerine açılır.
    - **Merkezi İstisna Delegasyonu (`HandlerExceptionResolver`):** `OncePerRequestFilter` katmanı `@RestControllerAdvice` (`GlobalExceptionHandler`) önünde çalıştığı için filter içinde doğrudan `throw new BaseException(...)` yapılmaz; `HandlerExceptionResolver` enjekte edilerek kota aşıldığında yanıt başlıklarına `X-Rate-Limit-Retry-After-Seconds` eklenir ve `handlerExceptionResolver.resolveException(request, response, null, new BaseException(MessageType.TOO_MANY_REQUESTS))` ile standart `ApiError` (`1012`, HTTP 429) dönülür.
- [ ] 3. **TDD Test Paketi:**
  - `RateLimiterTest` (Unit / Mockito): Tier eşleştirme, kota aşımında `HandlerExceptionResolver` delegasyonu (429) ve `X-Rate-Limit-Retry-After-Seconds` header doğrulaması.
  - `RateLimitIntegrationTest`: Bir istemcinin belirlenen kotayı aştığı anda 429 aldığı ve TTL süresi dolduktan sonra tekrar istek atabildiğinin testi.

---

### Görev 5.6: Redis Token Blacklist ve Güvenli Oturum Kapatma (Logout Flow & Zombie Token Prevention)
- [ ] 1. **Logout REST Ucu:**
  - `POST /api/v1/auth/logout`:
    - `@PreAuthorize("isAuthenticated()")`
    - İstekten gelen Bearer Access Token ayrıştırılır (`JwtTokenProvider` ile `jti` (UUID) claim'i ve kalan geçerlilik süresi `Expiration Date - Current Time` çıkarılır).
    - Ham JWT metni yerine kompakt ve güvenli `blacklist:token:{jti}` anahtarı kalan TTL süresi ile Redis'e yazılır (`JwtTokenProvider` token üretiminde halihazırda her Access Token'a benzersiz `jti` eklemektedir).
    - Kullanıcının veritabanındaki Refresh Token'ı silinir / geçersiz kılınır.
- [ ] 2. **JwtAuthenticationFilter Entegrasyonu:**
  - Filtreye Redis token blacklist kontrolü (`jti` üzerinden) eklenir:
    - Eğer token'ın `jti` değeri Redis kara listede mevcutsa, token imzası matematiksel olarak geçerli olsa dahi fail-secure:
    - İstek doğrudan `AuthEntryPointJwt` üzerinden `401 Unauthorized` (`1008` - INVALID_TOKEN / TOKEN_REVOKED) ile reddedilir.
- [ ] 3. **TDD Test Paketi:**
  - `AuthServiceLogoutTest`: Token `jti` değerinin kalan TTL ile kara listeye alınması ve refresh token'ın iptal edilmesi.
  - `JwtAuthenticationFilterBlacklistTest`: Logout yapılmış bir token ile korumalı bir uca erişilmeye çalışıldığında 401 dönüldüğünün doğrulanması.

---

## 3. Katı TDD ve Definition of Done (Aşama 5)
Aşama 5'in tamamlanmış sayılması için aşağıdaki kriterlerin tümü sağlanmalıdır:
1. `DistributedLockService` çoklu thread yarışlarında (`Race Condition`) veri bütünlüğünü %100 korumalıdır.
2. Koltuk 10 dakika kilitlendikten sonra süresi dolunca `SeatLockExpirationScheduler` ile otomatik `AVAILABLE` statüsüne geri dönmelidir.
3. Katı Rezervasyon Modeli (Strict Hold-Before-Purchase) gereği yalnızca süresi dolmamış `LOCKED` statüsündeki koltuklar ve yalnızca kilitleyen kullanıcı tarafından satın alınabilmeli (`LOCKED` $\rightarrow$ `SOLD`); `AVAILABLE` koltuğa doğrudan satın alma veya başka kullanıcının koltuğuna erişim denemeleri (`400 Bad Request` / `403 Forbidden` / `409 Conflict`) ile engellenmelidir.
4. `@Version` ile aynı koltuğa aynı anda gelen iki işlemden yalnızca biri başarılı olmalı, diğeri `409 Conflict` (`CONCURRENCY_OPTIMISTIC_LOCK`) almalıdır.
5. `@Idempotent` anotasyonu aynı `Idempotency-Key` ile gelen mükerrer istekleri engellemeli ve ikinci kez bilet basmamalıdır.
6. Aşırı istek gönderen istemcilere HTTP 429 Too Many Requests ve `X-Rate-Limit-Retry-After-Seconds` başlığı dönülmelidir.
7. Logout yapılmış JWT token'lar ile hiçbir API ucu çağrılamamalıdır (Zombie Token Koruması).
8. `./mvnw clean test` komutu **0 hata, 0 başarısızlık** ile tamamlanmalıdır.
