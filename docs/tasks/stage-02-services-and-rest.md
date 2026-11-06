# Aşama 2: Ortak Altyapı, Standart CRUD, DTO, Mapper, Global Exception Handling, Toplu Koltuk Üretimi, Dinamik Arama ve TDD

## 1. Amaç ve Kapsam
Bu aşamada:
1. `common` paketi altına kurumsal hata yönetimi, yanıt zarflama (`ControllerResponse`), sayfalanmış yanıt (`PageResponse<T>`) altyapısı kurulacak ve test edilecektir.
2. Veritabanı seviyesinde `is_deleted`, `created_by`, `last_modified_by` ve `outbox_events` şeması Flyway V3 ile kurulacak, `BaseEntity` güncellenecektir.
3. `User`, `Venue`, `Event`, `Seat`, `Ticket` domain modelleri için DTO, MapStruct Mapper, Spring Data JPA Repository, Service (TDD / Mockito ile) ve REST Controller katmanları yazılacaktır.
4. MongoDB Salon Krokisi (`MongoVenueSeatMap`) servis ve controller katmanı kurulacaktır.
5. `JdbcTemplate.batchUpdate()` ile 50.000 koltuğun optimize toplu üretimi (`SeatGenerationService`) gerçekleştirilecektir.
6. `EventSpecification` ile dinamik arama/filtreleme ve `@Profile("dev")` `DataInitializer` tohumlama servisi inşa edilecektir.

---

## 2. Alt Görevler (Sub-tasks)

### Görev 2.1: Ortak Çekirdek ve Testleri (Common Infrastructure & TDD)
- [x] 1. `common.exception.MessageType` (Enum): 1xxx Genel/Altyapı, 2xxx User, 3xxx Event, 4xxx Seat, 5xxx Ticket & Payment hata kodları.
- [x] 2. `common.exception.ErrorMessage` & `BaseException`
- [x] 3. `common.exception.ApiError<T>` (Düz / Flat Response)
- [x] 4. `common.exception.GlobalExceptionHandler` (`@RestControllerAdvice`)
- [x] 5. `common.response.ControllerResponse<T>`
- [x] 6. `common.response.GlobalResponseHandler` (`ResponseBodyAdvice<Object>`)
- [x] 7. `common.response.PageResponse<T>` (Sayfalanmış API yanıt modeli)
- [x] 8. `common` Katmanı Testleri:
  - `ErrorMessageTest` & `BaseExceptionTest` (Birim testler)
  - `PageResponseTest` (Birim testler)
  - `GlobalExceptionHandlerTest` (`@WebMvcTest`)
  - `GlobalResponseHandlerTest` (`@WebMvcTest`)

### Görev 2.2: Flyway V3 DB Göçü & Soft Delete / Outbox Şeması
- [x] `src/main/resources/db/migration/V3__add_audit_soft_delete_and_outbox.sql` dosyasının oluşturulması.
  - `users`, `venues`, `events`, `seats`, `tickets` tablolarına `created_by`, `last_modified_by`, `is_deleted` kolonlarının `ALTER TABLE` ile eklenmesi.
  - `outbox_events` tablosunun (`id`, `aggregate_type`, `aggregate_id`, `event_type`, `payload_json`, `status`, `created_at`) oluşturulması.

### Görev 2.3: BaseEntity ve Entity Güncellemeleri
- [x] `BaseEntity` içine `Boolean isDeleted = false`, `String createdBy`, `String lastModifiedBy` alanlarının eklenmesi.
- [x] `User`, `Venue`, `Event` sınıflarına `@SQLDelete(sql = "UPDATE {table} SET is_deleted = true WHERE id = ?")` ve Hibernate 6 `@SQLRestriction("is_deleted = false")` anotasyonlarının eklenmesi.
- [x] `OutboxEvent` entity'si ve `OutboxStatus` (PENDING, SENT, FAILED) enum'ının oluşturulması.

### Görev 2.4: DTO, Jakarta Validation ve MapStruct
- [x] DTO sınıflarının tanımlanması:
  - `UserCreateRequestDto`, `UserResponseDto`
  - `VenueCreateRequestDto`, `VenueResponseDto`
  - `EventCreateRequestDto`, `EventResponseDto`
  - `SeatResponseDto`
  - `TicketPurchaseRequestDto`, `TicketResponseDto`, `RefundRequestDto`
- [x] Jakarta validation anotasyonlarının (`@NotBlank`, `@Email`, `@Future`, `@PositiveOrZero` vb.) eklenmesi.
- [x] MapStruct arayüzlerinin (`UserMapper`, `VenueMapper`, `EventMapper`, `SeatMapper`, `TicketMapper`) tanımlanması (`componentModel = "spring"`).
- [x] **Mapper Unit Testleri:** `UserMapperTest`, `VenueMapperTest`, `EventMapperTest`, `SeatMapperTest`, `TicketMapperTest`.

### Görev 2.5: Repository Katmanı
- [x] Spring Data JPA interface'lerinin oluşturulması: `UserRepository`, `VenueRepository`, `EventRepository`, `SeatRepository`, `TicketRepository`, `OutboxEventRepository`.
- [x] MongoDB Repository: `MongoVenueMapRepository`.
- [x] JPQL/Derived query metotlarının (`findByEmail`, `findByEventId`, `findByStatus`, `findByVenueId`) yazılması.
- [x] **Repository Testleri (`@DataJpaTest`):** Özel sorguların, Soft Delete filtrelemesinin ve indekslerin doğrulanması.

### Görev 2.6: Servis Katmanı ve TDD (Unit Tests)
- [x] Servis arayüzleri ve implementasyonları: `UserService`, `VenueService`, `EventService`, `SeatService`, `TicketService`.
- [x] Bulunamama ve iş kuralı ihlali durumlarında `BaseException(MessageType....)` fırlatılması.
- [x] **TDD / Unit Tests:** Her servis için JUnit 5 ve Mockito ile `UserServiceTest`, `VenueServiceTest`, `EventServiceTest`, `SeatServiceTest`, `TicketServiceTest` yazılması.

### Görev 2.7: REST Controller Katmanı
- [x] Controller uçları: `/api/v1/users`, `/api/v1/venues`, `/api/v1/events`, `/api/v1/seats`, `/api/v1/tickets`.
- [x] `@Valid` anotasyonlarının eklenmesi, doğrudan DTO dönüşü (Zarflama `GlobalResponseHandler` tarafından).
- [x] **Controller Slice Testleri (`@WebMvcTest` / MockMvc):** Endpoint'lerin DTO doğrulama, HTTP status ve response format testleri.

### Görev 2.8: MongoDB Salon Krokisi Servis Katmanı
- [x] `VenueSeatMapService` ve `VenueSeatMapController` (`/api/v1/venues/{id}/seat-map`) yazılması.
- [x] 50.000 koltuklu JSON salon krokisi kayıt ve getirme iş kurallarının test edilmesi.

### Görev 2.9: Toplu Koltuk Üretimi (Bulk Seat Generation)
- [x] `SeatGenerationService` implementasyonu (`JdbcTemplate.batchUpdate()` ile 1.000'lik paketler halinde optimize SQL batch insert).
- [x] 50.000 koltuklu toplu üretim için süre ve veri bütünlüğü doğrulama testi.

### Görev 2.10: Sayfalama ve Dinamik Filtreleme (Specification & Criteria API)
- [x] `EventFilterRequestDto` arama/filtreleme kriter nesnesinin yazılması (`name`, `venueName`, `startDateFrom`, `startDateTo`, `status`, `userId`, `isVerified`).
- [x] `EventSpecification` sınıfının Criteria API ile modüler ve tip güvenli şekilde yazılması:
  - Büyük/küçük harf duyarsız metin araması (`cb.lower`, `%LIKE%` ile etkinlik adı ve mekan adı).
  - Esnek tarih aralığı filtrelemesi (`greaterThanOrEqualTo`, `lessThanOrEqualTo` veya `between`).
  - Statü (`EventStatus`), organizatör (`userId`) ve doğrulama rozeti (`isVerified`) dinamik predicate'leri.
- [x] `EventService` ve `EventServiceImpl` katmanına `searchEvents(EventFilterRequestDto filter, Pageable pageable)` metodunun eklenmesi (`PageResponse<EventResponseDto>` dönüşü).
- [x] `EventController` sınıfında `GET /api/v1/events` endpoint'inin filtre DTO'su ve `Pageable` desteğiyle güncellenmesi.
- [x] **TDD / Test Katmanı:**
  - `EventSpecificationTest` / `EventRepositoryTest` (`@DataJpaTest` ile tekli/çoklu dinamik filtre kombinasyonları testi).
  - `EventServiceTest` (Service katmanı sayfalama ve MapStruct DTO dönüşüm birim testi).
  - `EventControllerTest` (`@WebMvcTest` ile query parametreleri, sayfalama ve `GlobalResponseHandler` zarflama testi).

### Görev 2.11: Geliştirme Verisi Tohumlama (DataInitializer)
- [x] `@Profile("dev")` `DataInitializer` sınıfının (`CommandLineRunner`) yazılması.
- [x] 1 admin, 2 organizatör, 3 mekan (biri MongoDB krokili) ve 1 büyük konser verisinin otomatik tohumlanması.

### Görev 2.12: Swagger / OpenAPI Dokümantasyonu
- [ ] `springdoc-openapi-starter-webmvc-ui` entegrasyonu ve `OpenApiConfig.java` ile API dokümantasyonu.

---

## 3. Kabul Kriterleri (Definition of Done)
1. `./mvnw clean test` komutu tüm unit, mapper, repository ve slice testlerden 0 hata ile geçmelidir.
2. Geçersiz girdi yollandığında `GlobalExceptionHandler` standart `ApiError` dönmelidir.
3. Controller'lar doğrudan entity sınıfı dönmemeli, tamamen DTO izolasyonu sağlanmalıdır.
4. Hiçbir alt görev ilgili testleri yazılıp doğrulanmadan `PROGRESS.md`'de tamamlandı olarak işaretlenemez.