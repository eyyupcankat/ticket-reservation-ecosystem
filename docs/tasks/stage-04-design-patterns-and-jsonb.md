# Aşama 4: Tasarım Kalıpları, Gelişmiş Domain ve Fraud Önleme (State & Strategy Patterns, JSONB, Scheduling & Fraud Engine)

## 1. Amaç ve Kapsam
Bu aşamada:
1. **State Pattern:** Koltuk (`AVAILABLE`, `LOCKED`, `SOLD`, `BLOCKED`) ve Etkinlik (`DRAFT`, `PUBLISHED`, `SUSPENDED`, `CANCELLED`, `COMPLETED`) yaşam döngüleri sonlu durum makineleri (Finite State Machine) olarak State tasarım kalıbı ile modellenecek; `if-else` spagettisi engellenecek ve geçersiz durum geçişleri (`IllegalStateException` / fail-secure `BaseException`) garanti altına alınacaktır.
2. **Strategy Pattern:** Bilet fiyatlandırma motoru (`PricingStrategy`) ile `StandardPricingStrategy`, `EarlyBirdPricingStrategy` ve `DemandSurgePricingStrategy` algoritmaları Open-Closed prensibine (OCP) uygun biçimde tasarlanacaktır.
3. **JSONB Entegrasyonu:** PostgreSQL'in güçlü JSONB özelliği kullanılarak `events.event_type` sütunu şemasız dinamik detayları (Sanatçı listesi, yaş sınırı, kapı açılış saati, özel kurallar) taşıyacak şekilde Hibernate 6 `@JdbcTypeCode(SqlTypes.JSON)` ve Jackson ile eşlenecektir.
4. **Algoritmik Mekan Çakışma Önleyici (Zero-Admin Venue Scheduling Conflict Engine):** Global mekanlarda aynı zaman aralığında (`date` - `end_date`) ikinci bir etkinliğin açılmasını engelleyen matematiksel aralık çakışması (Overlap Query) mekanizması yazılacak ve insan admin onayına gerek kalmadan çift rezervasyon (`409 Conflict`) önlenecektir.
5. **Topluluk Tabanlı Güvenlik & Otomatik Askıya Alma (Event Reporting & Auto-Suspension):** Kullanıcıların sahte/hayali etkinlikleri raporlayabilmesi (`POST /api/v1/events/{id}/reports`) sağlanacak; bağımsız rapor sayısı güvenlik eşiğini (Threshold: 5 rapor) aştığı anda State Pattern tetiklenerek etkinlik otomatik olarak `SUSPENDED` statüsüne çekilecek ve bilet satışları dondurulacaktır.
6. **Katı TDD & Definition of Done:** Her durum geçişi, fiyatlandırma stratejisi, overlap sorgusu ve raporlama akışı için birim (`JUnit 5 + Mockito`), JPA dilim (`@DataJpaTest`) ve web dilim (`@WebMvcTest`) testleri yazılacak; testler yeşile geçmeden alt görevler tamamlanmış sayılmayacaktır.

---

## 2. Alt Görevler (Sub-tasks)

### Görev 4.1: State Pattern ve Statü Geçiş Uçları (Seat & Event State Machines)
- [x] 1. **Koltuk Durum Makinesi (Seat State Machine):**
  - `SeatStatus` enum değerleri: `AVAILABLE`, `LOCKED`, `SOLD`, `BLOCKED`.
  - `seat.state.SeatState` interface'i:
    - `lock(Seat seat)`
    - `releaseLock(Seat seat)`
    - `sell(Seat seat)`
    - `block(Seat seat)`
    - `unblock(Seat seat)`
  - Somut durum sınıfları (Concrete States):
    - `AvailableSeatState`: `lock()` $\rightarrow$ `LOCKED`, `block()` $\rightarrow$ `BLOCKED`; `sell()` veya `releaseLock()` durumunda `BaseException(INVALID_SEAT_STATE_TRANSITION)`.
    - `LockedSeatState`: `releaseLock()` $\rightarrow$ `AVAILABLE`, `sell()` $\rightarrow$ `SOLD`; `block()` veya tekrar `lock()` durumunda `BaseException`.
    - `SoldSeatState`: Tüm geçişler kilitlidir (Terminal/Immutable State - Sadece iade durumunda kontrollü iade süreci tetiklenebilir).
    - `BlockedSeatState`: `unblock()` $\rightarrow$ `AVAILABLE`.
  - `Seat` entity'si içine `transitionTo(SeatState newState)` metodu ve JPA `@PostLoad` hook'u ile statüden ilgili State nesnesini ayağa kaldıran fabrika mantığı.
- [x] 2. **Etkinlik Durum Makinesi (Event State Machine):**
  - `EventStatus` enum değerleri: `DRAFT`, `PUBLISHED`, `SUSPENDED`, `CANCELLED`, `COMPLETED`.
  - `event.state.EventState` interface'i:
    - `publish(Event event)`
    - `suspend(Event event, String reason)`
    - `resume(Event event)`
    - `cancel(Event event, String reason)`
    - `complete(Event event)`
  - Somut durum sınıfları:
    - `DraftEventState`: Yalnızca `publish()` veya `cancel()` edilebilir.
    - `PublishedEventState`: `suspend()`, `cancel()` veya `complete()` edilebilir. Bilet satışına açıktır.
    - `SuspendedEventState`: Yalnızca Admin incelemesiyle `resume()` $\rightarrow$ `PUBLISHED` veya `cancel()` $\rightarrow$ `CANCELLED` edilebilir. **Bilet satışı kesinlikle engellenir.**
    - `CancelledEventState`: Son durumdur (Terminal State). Hiçbir geçişe izin verilmez.
    - `CompletedEventState`: Etkinlik başarıyla sonlanmıştır. Hakediş/Escrow sürecine hazırdır.
- [x] 3. **Statü Yönetim REST Endpoint'leri:**
  - `PATCH /api/v1/events/{id}/status`:
    - DTO: `EventStatusChangeRequestDto` (`@NotNull EventStatus targetStatus`, `String reason`).
    - Güvenlik: Yalnızca organizatör (`isEventOrganizer`) veya `ADMIN` çağırabilir. `SUSPENDED`'dan `PUBLISHED`'a geri dönüş yalnızca `ADMIN` yetkisindedir.
  - `PATCH /api/v1/seats/{id}/status`:
    - DTO: `SeatStatusChangeRequestDto` (`@NotNull SeatStatus targetStatus`).
    - Güvenlik: Yalnızca etkinlik organizatörü veya `ADMIN` koltuk bloke edebilir/açabilir (`BLOCKED`/`AVAILABLE`).
- [x] 4. **TDD Test Paketi:**
  - `SeatStateTest` & `EventStateTest` (Unit Tests): Tüm geçerli ve geçersiz geçiş matrisinin (State Transition Matrix) %100 kapsama ile doğrulanması.
  - `EventControllerStatusTest` & `SeatControllerStatusTest` (WebMvcTest): 200 OK, 400 Bad Request, 403 Forbidden, 409 Conflict durumlarının testi.

---

### Görev 4.2: Strategy Pattern ile Dinamik Fiyatlandırma Motoru (Pricing Engine)
- [x] 1. **Fiyatlandırma Strateji Arayüzü:**
  - `pricing.strategy.PricingStrategy`:
    - `calculatePrice(PricingContext context): BigDecimal`
    - `getStrategyType(): PricingStrategyType` (Enum: `STANDARD`, `EARLY_BIRD`, `DEMAND_SURGE`)
  - `PricingContext`: Koltuğun baz fiyatı (`basePrice`), etkinliğe kalan gün/saat, doluluk oranı (`occupancyRate: Double`), satın alma anındaki zaman damgası.
- [x] 2. **Somut Strateji Uygulamaları:**
  - `StandardPricingStrategy`: Baz fiyatı birebir döner (`basePrice`).
  - `EarlyBirdPricingStrategy`: Etkinliğe 30 günden fazla süre varsa %20 indirim uygular (`basePrice * 0.80`).
  - `DemandSurgePricingStrategy`: Doluluk oranı %80'in üzerindeyse %25 dinamik artış uygular (`basePrice * 1.25`).
- [x] 3. **Strateji Fabrikası ve Spring Entegrasyonu:**
  - `pricing.strategy.PricingStrategyFactory`: Spring `@Component` olarak tüm `PricingStrategy` bean'lerini bir `Map<PricingStrategyType, PricingStrategy>` olarak toplar ve türe göre OCP'ye uygun strateji nesnesini enjekte eder.
  - `PricingService` arayüzü ve uygulaması: Koltuk fiyatı sorgulanırken etkinliğin kuralına göre dinamik fiyatı hesaplar.
- [x] 4. **TDD Test Paketi:**
  - `StandardPricingStrategyTest`, `EarlyBirdPricingStrategyTest`, `DemandSurgePricingStrategyTest`: Farklı tarih ve doluluk senaryolarında kuruş hassasiyetinde (`RoundingMode.HALF_UP`) fiyat doğrulama testleri.
  - `PricingStrategyFactoryTest`: Bilinmeyen veya null strateji talebinde fail-secure hata yönetimi testleri.

---

### Görev 4.3: JSONB Entegrasyonu (Dinamik Etkinlik Detayları)
- [x] 1. **Dinamik Veri Modeli:**
  - `event.dto.EventMetadataDto`:
    - `List<String> artists`
    - `Integer ageRestriction` (Örn: 18)
    - `String doorsOpenTime` (Örn: "19:00")
    - `List<String> guidelines` (Örn: "Profesyonel kamera sokulamaz")
    - `Map<String, Object> extraAttributes`
- [x] 2. **PostgreSQL JSONB Hibernate 6 Mapping:**
  - `Event` entity'sinde `event_type` kolonunun Hibernate 6 `@JdbcTypeCode(SqlTypes.JSON)` ve `EventMetadataDto` tipiyle eşlenmesi.
- [x] 3. **Jackson Konfigürasyonu:**
  - Boş veya eksik alanlarda null-safety ve geriye dönük uyumluluk (Unknown properties ignore) ayarları.
- [x] 4. **TDD Test Paketi:**
  - `EventJsonbPersistenceTest` (`@DataJpaTest`): JSONB formatındaki nesnenin veritabanına JSON olarak yazılıp Java nesnesi olarak kayıpsız geri okunmasının testi.

---

### Görev 4.4: Algoritmik Mekan Çakışma Önleyici (Venue Scheduling Conflict Engine)
- [x] 1. **Tarih Aralığı Genişletmesi (Flyway V6 - Part 1):**
  - `events` tablosuna `end_date TIMESTAMP NOT NULL` kolonunun eklenmesi (Mevcut kayıtlar için `date + 3 saat` varsayılanı).
  - `Event` entity, `EventCreateRequestDto`, `EventUpdateRequestDto`, `EventResponseDto` alanlarına `endDate` eklenmesi; `@NotNull`, `@Future` ve `endDate.isAfter(date)` çapraz alan (cross-field) validasyonu.
- [x] 2. **Matematiksel Çakışma (Interval Overlap) JPQL Sorgusu:**
  - `EventRepository` içine:
    ```java
    @Query("SELECT COUNT(e) > 0 FROM Event e WHERE e.venue.id = :venueId " +
           "AND e.isDeleted = false AND e.status != 'CANCELLED' " +
           "AND (:excludeEventId IS NULL OR e.id != :excludeEventId) " +
           "AND (e.date < :newEndDate AND e.endDate > :newStartDate)")
    boolean existsConflictingEvents(
            @Param("venueId") UUID venueId,
            @Param("newStartDate") LocalDateTime newStartDate,
            @Param("newEndDate") LocalDateTime newEndDate,
            @Param("excludeEventId") UUID excludeEventId);
    ```
- [x] 3. **Servis Katmanı Kuralı & Fail-Secure Koruma:**
  - `EventService.createEvent` ve `EventService.updateEvent` metotlarında:
    - `existsConflictingEvents` çağrılır.
    - Çakışma varsa işlem iptal edilir ve `BaseException(MessageType.VENUE_ALREADY_BOOKED, HttpStatus.CONFLICT)` fırlatılır.
- [x] 4. **TDD Test Paketi:**
  - `EventRepositoryConflictTest` (`@DataJpaTest`):
    - Senaryo 1: Tam üst üste binen etkinlikler (Çakışma var $\rightarrow$ true).
    - Senaryo 2: Yeni etkinlik eskisinin içinde başlıyor (Çakışma var $\rightarrow$ true).
    - Senaryo 3: Yeni etkinlik eskisini kapsıyor (Çakışma var $\rightarrow$ true).
    - Senaryo 4: Biri bittiği dakika diğeri başlıyor (Sınır durumu $\rightarrow$ false / izin verilir).
    - Senaryo 5: İptal edilmiş (`CANCELLED`) etkinlik ile çakışma (İzin verilir $\rightarrow$ false).
  - `EventServiceConflictTest` (Unit Tests): `createEvent` ve `updateEvent` anında 409 Conflict istisnasının fırlatıldığının doğrulanması.

---

### Görev 4.5: Topluluk Tabanlı Güvenlik & Fraud Bildirim Sistemi (Event Reporting & Auto-Suspension)
- [x] 1. **Veritabanı Göçü (Flyway V7 & V8):**
  - `event_reports` tablosunun oluşturulması ve `is_verified_buyer` kolonu:
    ```sql
    CREATE TABLE event_reports (
        id UUID PRIMARY KEY,
        event_id UUID NOT NULL REFERENCES events(id),
        reporter_id UUID NOT NULL REFERENCES users(id),
        reason VARCHAR(50) NOT NULL,
        description TEXT,
        status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
        is_verified_buyer BOOLEAN NOT NULL DEFAULT FALSE,
        created_at TIMESTAMP NOT NULL,
        updated_at TIMESTAMP NOT NULL,
        created_by VARCHAR(255),
        last_modified_by VARCHAR(255),
        is_deleted BOOLEAN NOT NULL DEFAULT FALSE,
        CONSTRAINT uk_event_reporter UNIQUE (event_id, reporter_id)
    );
    CREATE INDEX idx_event_reports_event_status ON event_reports (event_id, status);
    CREATE INDEX idx_event_reports_event_status_buyer ON event_reports (event_id, status, is_verified_buyer);
    ```
- [x] 2. **Domain Varlıkları:**
  - `report.enums.ReportReason`: `FAKE_EVENT`, `VENUE_MISMATCH`, `ORGANIZER_FRAUD`, `INAPPROPRIATE_CONTENT`, `OTHER`.
  - `report.enums.ReportStatus`: `PENDING`, `AUTO_SUSPENDED`, `DISMISSED`, `ACTIONED`.
  - `report.entity.EventReport` (`extends BaseEntity`).
  - `report.repository.EventReportRepository`:
    - `boolean existsByEventIdAndReporterId(UUID eventId, UUID reporterId)`
    - `long countByEventIdAndStatus(UUID eventId, ReportStatus status)`
    - `long countByEventIdAndStatusAndIsVerifiedBuyer(UUID eventId, ReportStatus status, boolean isVerifiedBuyer)`
- [x] 3. **DTO ve Mapper:**
  - `EventReportCreateRequestDto` (`@NotNull ReportReason reason`, `@Size(max = 1000) String description`).
  - `EventReportResponseDto`.
  - `EventReportMapper` (MapStruct).
- [x] 4. **İş Mantığı ve Eşik Denetimi (EventReportService & Auto-Suspension):**
  - `EventReportService.reportEvent(UUID eventId, EventReportCreateRequestDto dto, String userEmail)`:
    - 1. Kullanıcının aynı etkinliği mükerrer şikayet etmesi engellenir (`ALREADY_REPORTED`).
    - 2. Şikayet eden kullanıcının bilet sahibi olup olmadığı kontrol edilir (`isVerifiedBuyer`).
    - 3. Şikayet `PENDING` statüsüyle kaydedilir.
    - 4. Etkinliğe ait doğrulanmış biletli şikayet sayısı sayılır (`countByEventIdAndStatusAndIsVerifiedBuyer(eventId, PENDING, true)`).
    - 5. **Anti-Sabotaj Kuralı:** Eğer doğrulanmış biletli `reportCount >= 5` ise:
      - `EventState.suspend(event, "Otomatik güvenlik eşiği aşıldı: " + reportCount + " adet doğrulanmış biletli müşteri şikayeti.")` çağrılır.
      - Etkinlik durumu `EventStatus.SUSPENDED` olarak kaydedilir.
      - Loglama yapılır (`log.warn(...)`) ve admin inceleme kuyruğuna düşer.
- [x] 5. **Bilet Satış Koruması (Ticket Purchase Guard):**
  - `TicketService` bilet oluşturma ucuna fail-secure kural:
    - `if (event.getStatus() != EventStatus.PUBLISHED)` ise işlem doğrudan `BaseException(MessageType.EVENT_NOT_AVAILABLE_FOR_PURCHASE, HttpStatus.CONFLICT)` ile reddedilir.
- [x] 6. **REST API Uçları:**
  - `POST /api/v1/events/{id}/reports`:
    - Yalnızca bilet alabilen roller (`USER`, `ADMIN`) şikayette bulunabilir (`@PreAuthorize("hasAnyRole('USER', 'ADMIN')")`).
  - `GET /api/v1/events/{id}/reports`:
    - `ADMIN` tüm raporları ve kullanıcı kimliklerini görür; `ORGANIZER` kendi etkinliğine gelen şikayetleri KVKK/misilleme koruması için `reporterId` maskeli görür (`@PreAuthorize("hasRole('ADMIN') or @securityService.isEventOrganizer(#id)")`).
- [x] 7. **TDD Test Paketi:**
  - `EventReportServiceTest` (Unit Tests): Rapor oluşturma, mükerrer rapor engeli, biletli 5. raporda etkinliğin otomatik `SUSPENDED` statüsüne geçişi, biletsiz raporda askıya alınmama anti-sabotaj doğrulaması, organizatör maskeleme doğrulaması.
  - `EventReportControllerTest` (WebMvcTest): 201 Created, 400 Bad Request, 409 Conflict, 404 Not Found durumlarının testi.
  - `TicketPurchaseSuspendedEventTest`: `SUSPENDED` durumundaki etkinliğe bilet satışının engellendiğinin entegrasyon testi.
  - `SecurityRbacTest`: Anonim 401, USER/ORGANIZER/ADMIN rol izinleri.

---

## 3. Katı TDD ve Definition of Done (Aşama 4)
Aşama 4'ün tamamlanmış sayılması için aşağıdaki kriterlerin tümü sağlanmalıdır:
1. `EventStatus` ve `SeatStatus` için State pattern sınıfları ve geçiş testleri eksiksiz yazılmış olmalıdır.
2. `PricingStrategy` stratejileri matematiksel hesaplamaları ile test edilmiş olmalıdır.
3. PostgreSQL JSONB mapping `@DataJpaTest` ile test edilmiş olmalıdır.
4. `existsConflictingEvents` overlap sorgusu tüm sınır şartlarıyla (5 farklı çakışma senaryosu) test edilmiş olmalıdır.
5. Topluluk raporlama mekanizması (5 rapor eşiğinde otomatik dondurma) test edilmiş olmalıdır.
6. `./mvnw clean test` komutu **0 hata, 0 başarısızlık** ile tamamlanmalıdır.

