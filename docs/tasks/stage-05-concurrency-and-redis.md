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
5. **Redisson Tabanlı Kademeli Hız Sınırlandırma (Tiered Rate Limiter with RRateLimiter):** API uç noktalarını DoS saldırılarına ve kaba kuvvet (brute-force) girişimlerine karşı korumak adına Redisson'un yerleşik Token Bucket algoritması (`RRateLimiter`) ile kademeli hız sınırlaması (Tier 1: 120 req/dk, Tier 2: 10 req/dk, Tier 3: 10 sn'de 5 req) kurgulanacak; `RateLimitService` arayüzü (DIP) arkasında izole edilip, `JwtAuthenticationFilter` sonrasında çalışan `RateLimitFilter` ile kota aşıldığında `HandlerExceptionResolver` üzerinden `429 Too Many Requests` + `X-Rate-Limit-Retry-After-Seconds` dönülecektir.
6. **Redis Token Blacklist & Güvenli Oturum Kapatma (Single-Device & Global Logout Flow):** JWT stateless yapısının en büyük zaafı olan "Token iptal edilememe" problemi iki ayrı senaryo ile çözülür:
   - *Tek Cihaz Çıkışı (`POST /api/v1/auth/logout`):* Header'daki Access Token `jti` ve gövdeden (`LogoutRequestDto`) alınan, aktif kullanıcıya aitliği doğrulanan Refresh Token `jti` değerleri kendi kalan ömürleri kadar `blacklist:token:{jti}` anahtarıyla Redis'e yazılır; diğer cihazlardaki oturumlar etkilenmez.
   - *Tüm Cihazlardan Çıkış (`POST /api/v1/auth/logout-all`):* Mevcut Access Token `jti` kara listeye alınır **ve** `blacklist:user:{email}:revoked_before` anahtarı **epoch saniye** (`Instant.now().getEpochSecond()`) olarak Refresh Token ömrü kadar TTL ile Redis'e yazılır. Doğrulamada katı küçüktür (`iatEpochSecond < revokedBeforeEpochSecond`) kullanılarak JWT saniye çözünürlüğü kaynaklı anlık yeniden giriş (same-second re-login) bug'ı önlenir.
7. **Redis Dayanıklılık, Hızlı Ön-Eleme ve Dağıtık Zamanlayıcı Sertleştirme (Resilience & Hardening):**
   - `hold:seat:{seatId}` anahtarının `SeatLockServiceImpl.lockSeat` başında O(1) Fast-Fail kalkanı olarak aktifleştirilmesi ve diğer tüm koltuk statü değişim yollarında (`PATCH /api/v1/seats/{id}/status`, `TicketServiceImpl.initiateRefund`) merkezi temizlik (`evictHoldKey`) ile senkron tutulması.
   - `SeatLockExpirationScheduler` için `DistributedLockService` tabanlı leader-only dağıtık kilit koruması ve 50.000 koltukluk yüklerde bellek/lease taşmasını önlemek için `Pageable` tabanlı batch temizliği.
   - Redis kesintilerinde (`RedisException`) güvenlik/eşzamanlılık katmanlarında (`GlobalExceptionHandler`, `RateLimitFilter`, `JwtAuthenticationFilter`) fail-closed `503 Service Unavailable` (`MessageType.SERVICE_UNAVAILABLE`) yanıtı dönülmesi ve `IdempotencyAspect` hata temizliğinin (`bucket.delete()`) güvenli `try-catch` ile korunması.
8. **Redis Okuma Önbelleği (Read Caching — Cache-Aside, Invalidation & Fail-Open):**
   - Yüksek okuma trafiği alan ve görece seyrek değişen `Event` ve `Venue` detay sorguları için `JsonJacksonCodec(objectMapper.copy())` serileştirmeli, sabit TTL (`maxIdleTime = 0`) destekli `@Cacheable` + mutasyonlarda (overload ve `EventService` üzerinden DDD uyumlu fraud auto-suspension dahil) transaction commit sonrası çalışan (`setTransactionAware(true)`) `@CacheEvict` ile veritabanı yükünün azaltılması (hızla değişen `Seat` durumu bilinçli olarak cache dışı bırakılır).
   - Okuma önbelleğinde Redis kesintisi yaşandığında `503` dönmek yerine özel `CacheErrorHandler` ile **Fail-Open (Degraded Mode)** çalışılarak doğrudan PostgreSQL'den okuma yapılması.
9. **Katı TDD ve Definition of Done:** Çoklu iş parçacığı (Multi-threading / `ExecutorService`), kilit yarışları (Race Condition), TTL zaman aşımı, Idempotency, AOP, Fail-Closed 503 ve Cache Invalidation testleri eksiksiz yazılacak; `./mvnw clean test` sıfır hata ile geçmeden hiçbir alt görev tamamlandı sayılmayacaktır.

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
- [x] 1. **Bağımlılık ve Özel Anotasyon:**
  - `pom.xml` dosyasına `spring-boot-starter-aop` bağımlılığının eklenmesi.
  - `common.idempotency.annotation.Idempotent`:
    - `String key() default ""` (SpEL destekli veya Header bazlı)
    - `long expireTimeMs() default 120000` (2 dakika varsayılan TTL)
- [x] 2. **AOP Aspect Implementasyonu (`IdempotencyAspect`):**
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
- [x] 3. **Finansal Uçlara Entegrasyon:**
  - `POST /api/v1/tickets` (Bilet Satın Alma) ve `POST /api/v1/tickets/{id}/refund` (Bilet İade) uçlarına `@Idempotent` eklenmesi.
- [x] 4. **TDD Test Paketi:**
  - `IdempotencyAspectTest` (Unit Tests): İlk istekte metot icrası, ikinci istekte JSON cache'ten dönme, `PROCESSING` durumunda 409 fırlatma, farklı payload ile aynı key geldiğinde `IDEMPOTENCY_PAYLOAD_MISMATCH` fırlatma, metot exception fırlattığında `PROCESSING` kilidinin temizlenmesi.
  - `TicketPurchaseIdempotencyIntegrationTest`: Aynı `Idempotency-Key` ile art arda atılan 5 istekte karttan/veritabanından yalnızca 1 kez bilet kesildiğinin ve farklı kullanıcıların aynı key'i kullanmasının birbirini etkilemediğinin doğrulanması.

---

### Görev 5.5: Redisson Tabanlı Kademeli Hız Sınırlandırma (Tiered Rate Limiter with Redisson RRateLimiter)
- [x] 1. **Rate Limiting Mimarisi, DIP Soyutlaması & Redisson RRateLimiter:**
  - Ekstra harici kütüphane bağımlılığı olmaksızın Redisson'un yerleşik `RRateLimiter` (Token Bucket) motorunun kullanılması.
  - **DIP ve Test İzolasyonu (`RateLimitService`):** `common.ratelimit.RateLimitService` arayüzü ve `RedissonRateLimitServiceImpl` implementasyonu oluşturulur. Bu sayede `RateLimitFilter` doğrudan `RedissonClient`'a bağımlı olmaz ve `@WebMvcTest` slice testlerinde kolayca mock'lanabilir.
  - `common.ratelimit.RateLimitTier` enum:
    - `TIER_1_GENERAL`: 120 istek / dakika (Genel okuma / `GET` sorguları)
    - `TIER_2_MUTATION`: 10 istek / dakika (Event/Venue oluşturma, profil güncelleme vb. mutasyonlar)
    - `TIER_3_CRITICAL`: 10 saniyede en fazla 5 istek (Kritik auth & finansal/kilit uçları)
  - **Redis Bellek Sızıntısı Önlemi (TTL Yönetimi):** `RRateLimiter` anahtarlarına (`bucket:ratelimit:{tier}:{id}`) varsayılan olarak TTL atanmadığı için, her kota oluşturma/kontrolünde `rateLimiter.expire(Duration.ofSeconds(...))` ile pencere süresinin 2 katı kadar TTL verilir.
  - **Tier Eşleştirme Kural Haritası (Deterministik & Fail-Secure Fallback):**
    - `TIER_3_CRITICAL`: `POST /api/v1/auth/login`, `POST /api/v1/auth/register`, `POST /api/v1/auth/refresh`, `POST /api/v1/tickets`, `POST /api/v1/tickets/*/refund`, `POST /api/v1/seats/*/lock`, `POST /api/v1/seats/*/unlock`.
    - `TIER_2_MUTATION`: Yukarıdaki kritik uçlarla eşleşmeyen tüm `POST`, `PUT`, `PATCH`, `DELETE` istekleri (yeni eklenecek uçların korumasız kalmaması için varsayılan mutasyon kovası).
    - `TIER_1_GENERAL`: Eşleşmeyen tüm `GET` istekleri.
- [x] 2. **Filter Katmanı, Zincir Sırası, Double-Execution Önlemi ve Hata Yönetimi:**
  - `RateLimitFilter` (`OncePerRequestFilter`):
    - **Hariç Tutulan İstekler (`shouldNotFilter`):** `OPTIONS` (CORS pre-flight), `/swagger-ui/**`, `/v3/api-docs/**` ve `/swagger-ui.html` istekleri gereksiz kota tüketmemesi için rate limit dışında tutulur.
    - **Double-Filter Execution Önlemi:** `RateLimitFilter`'ın hem Servlet Container hem Security Filter Chain tarafından iki kez çalıştırılıp tek istekte 2 kota düşmesini engellemek için `FilterRegistrationBean<RateLimitFilter>` ile `registration.setEnabled(false)` yapılır (veya `@Component` kullanılmadan yalnızca `SecurityConfig` içinde yönetilir).
    - **Security Filter Zinciri Sırası:** `SecurityConfig` içinde **`JwtAuthenticationFilter`'dan SONRA** konumlandırılır. Kimliği doğrulanmış kullanıcılar için kova anahtarı (`bucket:ratelimit:{tier}:{id}`) `Authentication.getName()` (email) üzerinden, anonim istekler için ise IP spoofing'i önlemek adına `X-Forwarded-For` yerine `request.getRemoteAddr()` üzerinden açılır.
    - **Merkezi İstisna Delegasyonu (`HandlerExceptionResolver`):** `OncePerRequestFilter` katmanı `@RestControllerAdvice` (`GlobalExceptionHandler`) önünde çalıştığı için filter içinde doğrudan `throw new BaseException(...)` yapılmaz; `HandlerExceptionResolver` enjekte edilerek kota aşıldığında yanıt başlıklarına `X-Rate-Limit-Retry-After-Seconds` eklenir ve `handlerExceptionResolver.resolveException(request, response, null, new BaseException(MessageType.TOO_MANY_REQUESTS))` ile standart `ApiError` (`1012`, HTTP 429) dönülür.
- [x] 3. **TDD Test Paketi:**
  - `RateLimitServiceTest` / `RateLimitFilterTest` (Unit / Mockito): Tier eşleştirme (login/register/refresh/tickets/lock $\rightarrow$ Tier 3, diğer mutasyonlar $\rightarrow$ Tier 2, GET $\rightarrow$ Tier 1), `shouldNotFilter` (OPTIONS/Swagger), `getRemoteAddr()` kimlik ayrımı, kota aşımında `HandlerExceptionResolver` delegasyonu (429) ve `X-Rate-Limit-Retry-After-Seconds` header doğrulaması.
  - `RateLimitIntegrationTest`: Bir istemcinin belirlenen kotayı aştığı anda 429 aldığı ve pencere süresi dolduktan sonra tekrar istek atabildiğinin gerçek Redis üzerinde testi.

---

### Görev 5.6: Redis Token Blacklist ve Güvenli Oturum Kapatma (Single-Device & Global Logout Flow)
- [x] 1. **SecurityConfig, DTO & Logout REST Uçları:**
  - **SecurityConfig Güncellemesi:** `SecurityConfig` içindeki genel `.requestMatchers("/api/v1/auth/**").permitAll()` kuralından **önce** `.requestMatchers(HttpMethod.POST, "/api/v1/auth/logout", "/api/v1/auth/logout-all").authenticated()` kuralı tanımlanır (token'sız istekler doğrudan `AuthEntryPointJwt` ile 401 alır).
  - **`JwtTokenProvider` `jti` Güvencesi:** Üretilen tüm Access ve Refresh Token'ların benzersiz `jti` (`UUID.randomUUID().toString()`) claim'i taşıdığı garanti edilir; `jti` eksik/boş token'lar fail-secure reddedilir.
  - **`POST /api/v1/auth/logout` (Tek Cihazdan Çıkış):**
    - `@PreAuthorize("isAuthenticated()")`
    - Request body (`LogoutRequestDto`): `refreshToken` (`@NotBlank`).
    - Header'daki Bearer Access Token'dan `jti`, `subject` (email) ve kalan geçerlilik süresi çıkarılarak `blacklist:token:{accessJti}` anahtarı kalan TTL kadar Redis'e yazılır.
    - Body'den gelen `refreshToken` doğrulanır (token tipi `REFRESH` ve `subject == authenticatedUserEmail` kontrolü ile IDOR koruması sağlanır); `jti` değeri kalan ömrü kadar `blacklist:token:{refreshJti}` olarak Redis'e yazılır.
    - Kullanıcının diğer cihazlardaki aktif oturumları etkilenmez.
  - **`POST /api/v1/auth/logout-all` (Tüm Cihazlardan Çıkış / Global Logout):**
    - `@PreAuthorize("isAuthenticated()")`
    - Mevcut Access Token `jti` değeri kalan TTL kadar `blacklist:token:{accessJti}` olarak Redis'e yazılır.
    - `blacklist:user:{email}:revoked_before` anahtarı **epoch saniye** (`Instant.now().getEpochSecond()`) değeri ve Refresh Token ömrü (`refreshExpirationMs`) kadar TTL ile Redis'e yazılır (Aşama 6.7'deki şifre değişikliği/sıfırlama akışlarında da yeniden kullanılabilir).
- [x] 2. **TokenBlacklistService, `JwtAuthenticationFilter` & Refresh Akışı Entegrasyonu:**
  - DIP prensibi gereği `TokenBlacklistService` arayüzü ve `RedisTokenBlacklistServiceImpl` implementasyonu oluşturulur (`@WebMvcTest` ve unit test izolasyonu için).
  - `JwtAuthenticationFilter` (Access Token doğrulaması) ve `AuthServiceImpl.refreshToken` (Refresh Token doğrulaması) adımlarına şu kontroller eklenir:
    1. Token'ın `jti` değeri `blacklist:token:{jti}` içinde mevcutsa, **veya**
    2. Kullanıcının `blacklist:user:{email}:revoked_before` kaydı varsa ve token'ın `iat` değeri saniye bazında bu zamandan **katı biçimde küçükse** (`iatEpochSecond < revokedBeforeEpochSecond` — saniye içi yeniden login bug'ını önlemek için `<=` yerine `<` kullanılır; aynı saniyedeki eski token ise 1. maddedeki `jti` ile yakalanır),
    - Token imzası matematiksel olarak geçerli olsa dahi fail-secure olarak reddedilir (`401 Unauthorized` - `INVALID_TOKEN` / `TOKEN_REVOKED`).
- [x] 3. **TDD Test Paketi:**
  - `AuthServiceLogoutTest`: Tek cihaz logout (Access + Refresh `jti` kara listeye alınması, başka kullanıcıya ait Refresh Token ile IDOR denemesinin 403/401 ile reddedilmesi), global logout (`logout-all` ile `revoked_before` saniye kaydı + aynı saniyede yeniden login olan taze token'ın reddedilmemesi), logout sonrası eski Refresh Token ile `/api/v1/auth/refresh` çağrısının 401 ile reddedilmesi.
  - `JwtAuthenticationFilterBlacklistTest`: Kara listeye alınmış Access Token (`jti` veya `iatEpochSecond < revokedBeforeEpochSecond`) ile korumalı bir uca erişilmeye çalışıldığında 401 dönüldüğünün doğrulanması.

---

### Görev 5.7: Redis Dayanıklılık, Hızlı Ön-Eleme ve Dağıtık Zamanlayıcı Sertleştirme (Resilience & Hardening)
- [x] 1. **Fast-Fail Hold Kontrolü & Merkezi Hold Senkronizasyonu (`hold:seat:{seatId}`):**
  - `SeatLockServiceImpl.lockSeat` metodunun başında (Redisson mutex'i alınmadan ve PostgreSQL'e gidilmeden önce) `hold:seat:{seatId}` okunur.
  - Eğer Redis'te aktif bir hold kaydı varsa ve değeri mevcut `userId`'den farklıysa, DB ve mutex sırasına hiç girmeden anında `409 Conflict` (`SEAT_ALREADY_RESERVED_BY_OTHER`) dönülür. Aynı kullanıcıya aitse veya kayıt yoksa mutex + DB adımına geçilir.
  - **Merkezi Hold Temizliği (Stale Hold Önlemi):** `SeatLockService` üzerinde `evictHoldKey(UUID seatId)` sorumluluğu merkezileştirilir; `PATCH /api/v1/seats/{id}/status` ile koltuk statüsü değiştirildiğinde ve `TicketServiceImpl.initiateRefund` içinde `PENDING` bilet iptal edilip koltuk `AVAILABLE` yapıldığında bu metot çağrılarak bayat `hold:seat:{seatId}` anahtarlarının yanlış `409` üretmesi engellenir.
  - DB (`locked_by` ve `lock_expires_at`) her zaman son karar verici (Source of Truth) olarak korunur.
- [x] 2. **Dağıtık Scheduler Koruması & Pageable Batch Temizliği (`SeatLockExpirationScheduler`):**
  - Çoklu uygulama instance'ının aynı saniyede süresi dolmuş koltukları çekip birbirleriyle `OptimisticLockException` yarışına girmesini önlemek için `SeatLockExpirationScheduler`, `DistributedLockService.tryLock("lock:scheduler:seat-expiration", 0, 50_000)` ile sarılır.
  - Kilidi alamayan ikincil instance'lar o döngüyü güvenle atlar (`DEBUG` logu ile), kilidi alan leader instance işlemi tamamlayıp `finally` bloğunda kilidi bırakır.
  - **Pageable Batch Optimizasyonu:** 50.000 koltukluk etkinliklerde binlerce kilidin aynı anda düşmesi durumunda bellek baskısı ve 50 saniyelik `leaseTime` aşımını önlemek için `SeatRepository` sorgusu `Pageable` destekli (`findByStatusAndLockExpiresAtBefore(SeatStatus status, Instant now, Pageable pageable)`) hale getirilir ve `SeatLockServiceImpl.releaseExpiredLocks()` içinde batch limiti (örn. `PageRequest.of(0, 500)`) ile işlenir.
- [x] 3. **Fail-Closed Redis Kesinti Politikası (HTTP 503 Service Unavailable):**
  - `MessageType` içine `SERVICE_UNAVAILABLE` (HTTP 503) eklenir.
  - `GlobalExceptionHandler` içinde `org.redisson.client.RedisException` yakalanarak standart `ApiError` (`503 Service Unavailable`) formatında dönülür (`DistributedLockService`, `IdempotencyAspect` ve servis katmanları için).
  - **Filtre Katmanı Davranışı:**
    - `RateLimitFilter` içinde `rateLimitService.tryConsume(...)` çağrısı `try-catch (RedisException)` ile sarılır; kesinti anında hata sessizce yutulmaz (fail-closed) ve `HandlerExceptionResolver` üzerinden standart `503 Service Unavailable` yanıtı üretilir.
    - `JwtAuthenticationFilter` halihazırda `try-catch (Exception)` ile tüm istisnaları `HandlerExceptionResolver`'a delege ettiği için `@ExceptionHandler(RedisException.class)` eklendiğinde ek `try-catch` gerekmeden otomatik olarak `503` döner.
  - **IdempotencyAspect Güvenli Temizlik:** `IdempotencyAspect` içindeki `catch (Throwable ex)` bloğundaki `bucket.delete()` çağrısı ayrı bir `try-catch (Exception cleanupEx)` ile sarılır; böylece Redis kesintisi sırasında `bucket.delete()` ikinci bir `RedisException` fırlatarak asıl iş kuralı veya ilk Redis hatasını maskelemez (cleanup hatası `warn` olarak loglanır).
- [x] 4. **TDD Test Paketi:**
  - `SeatLockServiceTest` güncellemesi: Başka kullanıcıya ait aktif `hold:seat:{seatId}` varken mutex ve DB çağrılmadan `409 Conflict` dönülmesinin (Fast-Fail), `evictHoldKey` çağrısının ve `releaseExpiredLocks()` içinde `Pageable` batch parametresiyle sorgu atıldığının doğrulanması.
  - `SeatServiceImpl` / `TicketServiceImpl` test güncellemeleri: `PATCH /seats/{id}/status` ve `PENDING` bilet iptalinde `evictHoldKey(seatId)` çağrısının doğrulanması.
  - `SeatLockExpirationSchedulerTest` güncellemesi: Dağıtık kilit alınamadığında `releaseExpiredLocks()` metodunun çağrılmadığının, alındığında ise çalışıp kilidi serbest bıraktığının doğrulanması.
  - `IdempotencyAspectTest` güncellemesi: `catch` bloğunda `bucket.delete()` `RedisException` fırlattığında asıl istisnanın maskelenmediğinin doğrulanması.
  - `RateLimitFilterTest`, `JwtAuthenticationFilterBlacklistTest` ve `GlobalExceptionHandlerTest` güncellemeleri: `RedisException` fırlatıldığında standart `ApiError` + HTTP `503 Service Unavailable` dönüldüğünün doğrulanması.

---

### Görev 5.8: Redis Okuma Önbelleği ve Geçersizleştirme (Read Caching — Cache-Aside, Invalidation & Fail-Open)
- [x] 1. **Spring Cache, JsonJacksonCodec, Transaction-Aware & Fail-Open CacheErrorHandler Konfigürasyonu:**
  - `pom.xml` içine `spring-boot-starter-cache` eklenmesi (yoksa) ve `@EnableCaching` yapılandırması.
  - `CacheConfig` üzerinde `RedissonSpringCacheManager` bean tanımı:
    - Spring Boot 4.1.0 + Redisson 3.44.0 uyumluluğu ve `EventResponseDto` / `VenueResponseDto` içindeki `LocalDateTime`, `UUID` ve `Map<String, Object>` (`eventDetails`) alanlarının sorunsuz serileştirilmesi için varsayılan codec yerine **`new JsonJacksonCodec(objectMapper.copy())`** (`JavaTimeModule` kayıtlı proje `ObjectMapper`'ının izole kopyası) kullanılır. `objectMapper.copy()` kullanımı zorunludur; böylece Redisson'un default typing / codec yapılandırmasının uygulamanın global HTTP REST JSON `ObjectMapper` bean'ini bozması (yanıtlarına `@class` sızması vb.) önlenir.
    - `events` önbelleği: 5 dakika sabit TTL (`ttl = 5 dk`, `maxIdleTime = 0`).
    - `venues` önbelleği: 10 dakika sabit TTL (`ttl = 10 dk`, `maxIdleTime = 0`).
    - Sliding expiration yerine sabit TTL uygulamak için `maxIdleTime = 0` açıkça belirtilir.
  - **Transaction-Aware Eviction (`setTransactionAware(true)`):** `RedissonSpringCacheManager` üzerinde `setTransactionAware(true)` (veya `TransactionAwareCacheManagerProxy`) etkinleştirilir; böylece `@CacheEvict` mutasyon metodu dönüşünde değil, PostgreSQL transaction'ı **commit edildikten hemen sonra** çalışır ve eşzamanlı okuma isteklerinin commit öncesi eski veriyi cache'e geri yazması (Cache-Aside race condition) engellenir.
  - **Fail-Open Okuma Politikası (`CacheErrorHandler`):** `CachingConfigurer` üzerinden özel `CacheErrorHandler` tanımlanır; okuma önbelleği işlemlerinde (`get`, `put`, `evict`, `clear`) Redis kesintisi yaşanırsa `503` dönülmek yerine uyarı loglanır ve akış doğrudan PostgreSQL'e düşerek (Degraded Mode) kesintisiz devam eder (güvenlik ve concurrency katmanlarındaki Fail-Closed sınırından bilinçli olarak ayrılır).
  - **Bilinçli Kapsam Dışı (Stale Data Koruması):** Yüksek frekanslı yazmaya maruz kalan `Seat` durumu/listesi önbelleğe alınmaz.
- [x] 2. **Cache-Aside, Tam Kapsamlı Eviction & Mimari Varsayımlar:**
  - `EventServiceImpl.getEventById`: `@Cacheable(value = "events", key = "#id")`.
  - `EventServiceImpl` mutasyonları: `updateEvent`, `verifyEvent`, `deleteEvent` ve Spring AOP self-invocation tuzağını önlemek için **`updateEventStatus(UUID, EventStatusChangeRequestDto)` ile `updateEventStatus(UUID, EventStatus)` overload'larının HER İKİSİNE DE** `@CacheEvict(value = "events", key = "#id")` eklenir.
  - **Fraud Auto-Suspension Eviction (DDD Sınırı):** Rapor servisi (`EventReportServiceImpl`) eşik değer aşımında etkinliği otomatik `SUSPENDED` statüsüne çekerken doğrudan `eventRepository.save(...)` ile önbelleği bayat bırakmamalı ve `CacheManager`'a da doğrudan bağlanmamalıdır; bunun yerine **yalnızca `EventService`** üzerinden (örn. `eventService.evictEventCache(eventId)` veya sistem askıya alma metodu) `events` önbelleğinden ilgili `eventId` kaydını temizlemelidir. Böylece `report` bounded context'i, `event` modülünün cache adına ve Redis detaylarına bağımlı kalmaz.
  - `VenueServiceImpl.getVenueById`: `@Cacheable(value = "venues", key = "#id")`.
  - `VenueServiceImpl` mutasyonları (`updateVenue`, `deleteVenue`): `@CacheEvict(value = "venues", key = "#id")`.
  - **Snapshot Politikası (`Venue` $\rightarrow$ `Event`):** `Event.venueName` ve `Event.venueAddress` alanları etkinlik oluşturma anında alınan bilinçli snapshot kopyalarıdır. Bu nedenle `updateVenue` yalnızca `venues` önbelleğini temizler, `events` önbelleğine dokunmaz (bir etkinliğin mekan bilgisi güncellenecekse `PUT /api/v1/events/{id}` çağrısı `events` cache'ini temizler).
  - **Role-Bağımsız Cache Kuralı (Javadoc & Güvenlik Notu):** `getEventById` ve `getVenueById` üzerinde `key = "#id"` kullanımı yalnızca her iki metodun da tüm rollere ortak, role-bağımsız DTO dönmesi koşuluyla güvenlidir. İleride bu uçlara rol/sahiplik kısıtı veya alan maskeleme eklenirse, yetki kontrolü `@Cacheable` metodunun **dışında** (Controller `@PreAuthorize` veya üst servis katmanı) yapılmalı ya da cache anahtarına rol/scope eklenmelidir; bu kural her iki metodun Javadoc'una açıkça not düşülür.
- [x] 3. **Ön-Sertleştirme — `IdempotencyAspect` Dual-Write Koruması:**
  - `IdempotencyAspect.enforceIdempotency` içinde `joinPoint.proceed()` başarıyla tamamlanıp DB commit edildikten **sonra** çalışan `bucket.set(serializeRecord(completedRecord), ttl)` çağrısı ayrı bir `try-catch (Exception)` bloğuyla sarılır.
  - Redis bu aşamada hata verirse (`RedisException` vb.) uyarı (`warn`) loglanır ve başarılı `result` istemciye dönülür; böylece bilet DB'de kesilmiş olmasına rağmen kullanıcıya yanlış HTTP `503` dönülmesi önlenir.
- [x] 4. **TDD Test Paketi:**
  - `EventCacheIntegrationTest` / `VenueCacheIntegrationTest`:
    - İlk `getById` çağrısında repository'nin 1 kez çağrıldığı, ikinci çağrıda sonucun Redis cache'ten döndüğü (Cache Hit) ve `LocalDateTime` / `eventDetails` alanlarının `JsonJacksonCodec(objectMapper.copy())` ile eksiksiz deserialize edildiği; ayrıca HTTP REST JSON çıktılarının `@class` sızdırmadan izole kaldığı.
    - `update`, her iki `updateEventStatus` overload'ı, `verify`, `delete` ve `EventService` üzerinden tetiklenen fraud auto-suspension mutasyonları sonrasında transaction-aware eviction ile önbelleğin commit sonrası temizlendiği ve sonraki `getById` çağrısında güncel verinin DB'den çekildiği (Cache Eviction).
  - `CacheErrorHandlerTest`: Redis okuma/yazma sırasında `RedisException` fırlatıldığında `CacheErrorHandler`'ın hatayı yutup logladığı ve `getEventById` / `getVenueById` çağrılarının PostgreSQL'den veri dönerek çalışmaya devam ettiği (Fail-Open).
  - `IdempotencyAspectTest` güncellemesi: `joinPoint.proceed()` başarılı olduktan sonra `bucket.set(completedRecord)` çağrısı `RedisException` fırlattığında uyarı loglanıp başarılı sonucun maskelenmeden döndüğünün doğrulanması.

---

## 3. Katı TDD ve Definition of Done (Aşama 5)
Aşama 5'in tamamlanmış sayılması için aşağıdaki kriterlerin tümü sağlanmalıdır:
1. `DistributedLockService` çoklu thread yarışlarında (`Race Condition`) veri bütünlüğünü %100 korumalıdır.
2. Koltuk 10 dakika kilitlendikten sonra süresi dolunca `SeatLockExpirationScheduler` ile otomatik `AVAILABLE` statüsüne geri dönmeli; çoklu instance ortamında yalnızca leader instance `Pageable` batch ile çalışmalı ve `hold:seat:{seatId}` başkasının kilidi için O(1) Fast-Fail sağlamalıdır (tüm koltuk statü mutasyonlarında senkron temizlenerek).
3. Katı Rezervasyon Modeli (Strict Hold-Before-Purchase) gereği yalnızca süresi dolmamış `LOCKED` statüsündeki koltuklar ve yalnızca kilitleyen kullanıcı tarafından satın alınabilmeli (`LOCKED` $\rightarrow$ `SOLD`); `AVAILABLE` koltuğa doğrudan satın alma veya başka kullanıcının koltuğuna erişim denemeleri (`400 Bad Request` / `403 Forbidden` / `409 Conflict`) ile engellenmelidir.
4. `@Version` ile aynı koltuğa aynı anda gelen iki işlemden yalnızca biri başarılı olmalı, diğeri `409 Conflict` (`CONCURRENCY_OPTIMISTIC_LOCK`) almalıdır.
5. `@Idempotent` anotasyonu aynı `Idempotency-Key` ile gelen mükerrer istekleri engellemeli ve ikinci kez bilet basmamalıdır.
6. Aşırı istek gönderen istemcilere HTTP 429 Too Many Requests ve `X-Rate-Limit-Retry-After-Seconds` başlığı dönülmelidir.
7. Tek cihaz (`/logout`) veya tüm cihazlar (`/logout-all`) için çıkış yapılmış JWT Access/Refresh token'lar ile hiçbir API ucu çağrılamamalı, aynı saniyede yeniden giriş yapan taze token'lar yanlışlıkla reddedilmemelidir.
8. Redis erişim kesintisinde (`RedisException`) güvenlik ve eşzamanlılık katmanları (filtre, kilit, idempotency, blacklist) fail-closed davranarak standart `ApiError` ile HTTP `503 Service Unavailable` dönmeli; `IdempotencyAspect` cleanup işlemi asıl hatayı maskelememeli ve `joinPoint.proceed()` sonrası `bucket.set(...)` dual-write hatasında başarılı iş sonucu korunmalıdır.
9. `Event` ve `Venue` detay sorguları `JsonJacksonCodec(objectMapper.copy())` kullanan, sabit TTL (`maxIdleTime = 0`) ve `setTransactionAware(true)` özellikli Redis Cache-Aside (`@Cacheable`) ile hızlandırılmalı; mutasyonlarda (overload ve `EventService` üzerinden DDD uyumlu fraud auto-suspension dahil) `@CacheEvict` ile bayat veri (stale data) engellenmeli ve Redis kesintisinde `CacheErrorHandler` ile Fail-Open (DB fallback) çalışmalıdır.
10. `./mvnw clean test` komutu **0 hata, 0 başarısızlık** ile tamamlanmalıdır.
