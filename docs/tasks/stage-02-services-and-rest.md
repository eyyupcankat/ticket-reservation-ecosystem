# Aşama 2: Ortak Altyapı, CRUD, DTO, Mapper, Global Exception Handling ve TDD

## 1. Amaç ve Kapsam
Bu aşamada projenin ortak çekirdeği (`common`) altına kurumsal seviyede birleşik hata yönetimi ve otomatik yanıt zarflama mekanizması kurulacak; ardından veri modellerimiz (`User`, `Event`, `Seat`, `Ticket`) için DTO, MapStruct Mapper, Repository, Service (Unit Test / TDD ile) ve REST Controller katmanları inşa edilecektir.

---

## 2. Alt Görevler (Sub-tasks)

### Görev 2.1: Ortak Çekirdek (Common Infrastructure)

Aşağıdaki sınıflar `com.eyyupcankat.ticketreservation.common` altında oluşturulacak:

- [x] 1. **`common.exception.MessageType` (Enum):**
   - **Alanlar:** `code` (String), `message` (String), `httpStatus` (HttpStatus)
   - **Domain Kod Blokları ve HTTP Eşleştirme Standardı:**
     - `1000 - 1999`: Genel & Altyapı Hataları (`INTERNAL_SERVER_ERROR`, `CONFLICT`)
     - `2000 - 2999`: User Domain Hataları (`NOT_FOUND`, `CONFLICT`, `BAD_REQUEST`)
     - `3000 - 3999`: Event Domain Hataları (`NOT_FOUND`, `BAD_REQUEST`)
     - `4000 - 4999`: Seat & Reservation Domain Hataları (`NOT_FOUND`, `CONFLICT`, `BAD_REQUEST`)
     - `5000 - 5999`: Ticket & Payment Domain Hataları (`NOT_FOUND`, `BAD_REQUEST`)

   - **Mesaj ve Format Kurgulama Kuralı:**
     - Hata mesajları açıklayıcı olmalı ve dinamik aramalar/durumlar için uygun `%s` yer tutucuları içermelidir (Örn: alan bazlı sorgular için alan adı ve değeri, durum veya çakışma detayları).
     - Mesajlar `ErrorMessage` içindeki `String.format(messageType.getMessage(), args)` yapısıyla eksiksiz beslenebilir şekilde tasarlanmalıdır.

   - **Başlangıçta Kapsanacak Temel Hata Senaryoları (Baseline Scenarios):**
     - *Altyapı:* Genel beklenmeyen hata, Hostname çözülememe hatası, Veritabanı constraint/bütünlük ihlali.
     - *User:* Kullanıcı bulunamadı durumu, Kullanıcı zaten kayıtlı/mevcut durumu.
     - *Event:* Etkinlik bulunamadı durumu, Geçmişe dönük geçersiz etkinlik tarihi durumu, İptal edilmiş etkinliğe işlem yapma durumu.
     - *Seat:* Koltuk bulunamadı durumu, Koltuğun zaten rezerve/dolu olması durumu, Koltuğun kilitlenmeye uygun olmaması durumu, Kilit süresinin dolması durumu, Eşzamanlı çakışma (Optimistic Lock) durumu.
     - *Ticket & Payment:* Bilet bulunamadı durumu, Ödeme işleminin başarısız olması durumu.

   - **Genişletme Kuralı (Living Enum):**
     - İlerleyen servis ve controller aşamalarında yeni bir iş kuralı veya hata senaryosu doğduğunda, ajan bu domain kod bloklarına (1xxx - 5xxx) ve dinamik `%s` format kuralına sadık kalarak `MessageType` enum'ına yeni durumları serbestçe ekleyecektir.

- [x] 2. **`common.exception.ErrorMessage` & `BaseException`:**
   - `ErrorMessage`: `MessageType` ve `Object... args` alıp `String.format` ile mesajı oluşturan model.
   - `BaseException`: `RuntimeException` extend eden, `MessageType` ve `ErrorMessage` constructor'ları içeren ana iş istisnası.

- [x] 3. **`common.exception.ApiError<T>` (Düz/Flat Model):**
   - `@Data`, `@Builder`, `@JsonInclude(NON_NULL)`
   - Alanlar: `Integer status`, `String errorCode`, `T message`, `String path`, `LocalDateTime timestamp`, `String hostName`

- [x] 4. **`common.exception.GlobalExceptionHandler` (`@RestControllerAdvice`):**
   - `BaseException` -> `ex.getMessageType().getHttpStatus()` durum kodu ve `ApiError<String>`
   - `MethodArgumentNotValidException` -> Field validation map'i toplayan `ApiError<Map<String, List<String>>>`
   - `HttpMessageNotReadableException` -> `InvalidFormatException` ve `MismatchedInputException` ayrımı ile detaylı alan mesajı
   - `DataIntegrityViolationException` -> FK / Unique constraint ihlali mesajı (409 Conflict)
   - `ObjectOptimisticLockingFailureException` -> 409 Conflict ve `CONCURRENCY_OPTIMISTIC_LOCK`
   - `MethodArgumentTypeMismatchException` -> Parametre tipi uyuşmazlığı (400 Bad Request)
   - `Exception` -> 500 Internal Server Error ve `GENERAL_EXCEPTION`

- [x] 5. **`common.response.ControllerResponse<T>`:**
   - Alanlar: `Integer status`, `T payload`, `Long timestamp`
   - Static factory: `ControllerResponse.ok(payload, status)`

- [x] 6. **`common.response.GlobalResponseHandler` (`ResponseBodyAdvice<Object>`):**
   - Paket: `@RestControllerAdvice(basePackages = "com.eyyupcankat.ticketreservation")`
   - `supports`: `return !paramType.equals(Void.TYPE) && !paramType.equals(Void.class);`
   - `beforeBodyWrite`:
     - Eğer `body instanceof ApiError` veya `ControllerResponse` ise dokunmadan döner.
     - `StringHttpMessageConverter` durumunda `ObjectMapper` ile serialize ederek JSON olarak döner.
     - Diğer tüm tipleri `ControllerResponse.ok(body, status)` zarfına sarar.

7. **`common` Katmanı Testleri (TDD / DoD):**
   - [ ] `ErrorMessageTest` & `BaseExceptionTest`: Mesaj formatlama ve constructor chaining birim testleri.
   - [ ] `GlobalExceptionHandlerTest` (`@WebMvcTest`): `BaseException`, validasyon hataları, bozuk JSON ve genel exception senaryoları.
   - [ ] `GlobalResponseHandlerTest` (`@WebMvcTest`): Otomatik zarflama, String serialization ve hata bypass senaryoları.

### Görev 2.2: DTO, Jakarta Validation ve MapStruct
- [ ] DTO sınıflarının tanımlanması (`UserCreateRequestDto`, `UserResponseDto`, `EventCreateRequestDto`, `EventResponseDto`, `SeatResponseDto`, `TicketResponseDto` vb.).
- [ ] `@NotBlank`, `@Email`, `@PositiveOrZero`, `@Future` gibi Jakarta validation anotasyonlarının eklenmesi.
- [ ] MapStruct arayüzlerinin (`UserMapper`, `EventMapper`, `SeatMapper`, `TicketMapper`) tanımlanması (`componentModel = "spring"`).
- [ ] **Mapper Unit Testleri:** MapStruct mapper'larının null-safety ve alan eşleştirme testlerinin (`UserMapperTest`, `EventMapperTest` vb.) yazılması.

### Görev 2.3: Repository Katmanı
- [ ] `UserRepository`, `EventRepository`, `SeatRepository`, `TicketRepository` Spring Data JPA interface'lerinin oluşturulması.
- [ ] İhtiyaç duyulan JPQL/Derived query metotlarının (`findByEmail`, `findByEventId`, `findByStatus`) yazılması.
- [ ] **Repository Testleri (`@DataJpaTest`):** Özel türetilmiş sorguların ve indekslerin doğrulanması.

### Görev 2.4: Servis Katmanı ve TDD (Unit Tests)
- [ ] Servis arayüzleri ve implementasyonlarının (`UserServiceImpl`, `EventServiceImpl`, `SeatServiceImpl`, `TicketServiceImpl`) yazılması.
- [ ] Bulunamama durumlarında `throw new BaseException(MessageType....)` fırlatılması.
- [ ] **TDD / Unit Tests:** Her servis için `src/test/java/` altında JUnit 5 ve Mockito ile unit testlerinin yazılması (`UserServiceTest`, `EventServiceTest` vb.).
  - Başarılı durumlar (Happy path)
  - Bulunamadı durumları (`BaseException`)
  - İş kuralı ihlalleri

### Görev 2.5: REST Controller Katmanı
- [ ] `/api/v1/users`, `/api/v1/events`, `/api/v1/seats`, `/api/v1/tickets` endpoint'lerinin yazılması.
- [ ] `@Valid` anotasyonlarının eklenmesi.
- [ ] Controller'ların doğrudan DTO dönmesi (Zarflama `GlobalResponseHandler` tarafından yapılacak).
- [ ] **Controller Slice Testleri (`@WebMvcTest` / MockMvc):** Endpoint'lerin DTO doğrulama, HTTP status ve response format testleri.

### Görev 2.6: Swagger / OpenAPI Dokümantasyonu
- [ ] `springdoc-openapi-starter-webmvc-ui` bağımlılığının kontrolü / eklenmesi.
- [ ] Swagger konfigürasyonu (`OpenApiConfig.java`) ile API bilgilerinin tanımlanması.

---

## 3. Kabul Kriterleri (Definition of Done)
1. `./mvnw clean test` komutu tüm unit/slice testlerden 0 hata ile geçmelidir.
2. Geçersiz girdi yollandığında `GlobalExceptionHandler` standart `ApiError` dönmelidir.
3. Controller'lar doğrudan entity sınıfı dönmemeli, tamamen DTO izolasyonu sağlanmalıdır.
4. Hiçbir alt görev ilgili testleri yazılıp doğrulanmadan `PROGRESS.md`'de tamamlandı olarak işaretlenemez.