package com.eyyupcankat.ticketreservation.event.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.event.dto.EventCreateRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventFilterRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventResponseDto;
import com.eyyupcankat.ticketreservation.event.dto.EventStatusChangeRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventUpdateRequestDto;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.mapper.EventMapper;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.event.specification.EventSpecification;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * EventService'in production implementasyonu.
 *
 * <p>İş Kuralları:
 * - Etkinlik tarihi geçmişte olamaz → EVENT_DATE_IN_PAST
 * - Organizatör sistemde mevcut olmak zorundadır → USER_NOT_FOUND
 * - CANCELLED etkinlik tekrar aktife alınamaz → EVENT_ALREADY_CANCELLED
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EventServiceImpl implements EventService {

    private final EventRepository eventRepository;
    private final UserRepository userRepository;
    private final VenueRepository venueRepository;
    private final EventMapper eventMapper;
    private final SecurityService securityService;

    /**
     * Yeni etkinlik oluşturur.
     *
     * <p>Adım adım iş mantığı:
     * 1. Etkinlik tarihi şu andan önce ise EVENT_DATE_IN_PAST fırlatılır.
     *    (DTO'daki @Future validasyonu API girişini yakalar; bu kontrol servis katmanı güvencesidir.)
     * 2. Organizatör kullanıcı veritabanında mevcut mu kontrol edilir.
     * 3. İlgili mekan veritabanından çekilir, mekan detayları (name, address) doğrulanıp mühürlenir.
     * 4. Event entity oluşturulur ve kaydedilir.
     */
    @Override
    @Transactional
    public EventResponseDto createEvent(EventCreateRequestDto requestDto) {
        // İş Kuralı 1: Tarih geçmişte mi?
        if (requestDto.getDate() != null && requestDto.getDate().isBefore(LocalDateTime.now())) {
            throw new BaseException(MessageType.EVENT_DATE_IN_PAST, requestDto.getDate().toString());
        }

        // İş Kuralı 2: Organizatör var mı?
        userRepository.findById(requestDto.getUserId())
                .orElseThrow(() -> new BaseException(MessageType.USER_NOT_FOUND, "id", requestDto.getUserId().toString()));

        // İş Kuralı 3: Mekan var mı?
        Venue venue = venueRepository.findById(requestDto.getVenueId())
                .orElseThrow(() -> new BaseException(MessageType.VENUE_NOT_FOUND, "id", requestDto.getVenueId().toString()));

        // İş Kuralı 4: Mekan zaman çakışması (Zero-Admin Conflict Engine)
        boolean hasConflict = eventRepository.existsConflictingEvents(
                venue.getId(),
                requestDto.getDate(),
                requestDto.getEndDate(),
                null
        );
        if (hasConflict) {
            log.warn("Fail-Secure: Venue conflict detected for venue=[{}] between [{}] and [{}]",
                    venue.getId(), requestDto.getDate(), requestDto.getEndDate());
            throw new BaseException(
                    MessageType.VENUE_ALREADY_BOOKED,
                    venue.getId().toString(),
                    requestDto.getDate().toString(),
                    requestDto.getEndDate().toString()
            );
        }

        Event event = eventMapper.toEntity(requestDto);
        event.setVenueName(venue.getName());
        event.setVenueAddress(venue.getAddress());

        Event saved = eventRepository.save(event);
        log.info("Event created with id=[{}] name=[{}] venue=[{}]", saved.getId(), saved.getName(), venue.getName());
        return eventMapper.toResponseDto(saved);
    }

    /**
     * ID ile etkinlik getirir ve sonucu {@code events} Redis önbelleğinde saklar.
     *
     * <p><b>Mimarideki Rolü ve İş Akışı:</b>
     * Soft-delete edilmiş etkinlikler {@code @SQLRestriction} ile filtrelenmiş olduğundan
     * {@code Optional} boş gelir ve {@link MessageType#EVENT_NOT_FOUND} fırlatılır.
     * Başarılı okumalar {@code events} önbelleğine yazılır; sonraki aynı ID'li sorgular
     * veritabanına gitmeden Redis'ten yanıtlanır.
     *
     * <p><b>Önbellek Güvenliği — Rol-Bağımsız (Role-Agnostic) DTO Kuralı:</b>
     * {@code key = "#id"} yalnızca tüm rollere aynı alanları dönen rol-bağımsız DTO'lar
     * ({@link EventResponseDto}) döndürülürken güvenlidir. İleride rol/sahiplik kısıtlamaları
     * veya kullanıcıya özel alan maskeleme eklenirse, yetkilendirme denetimi {@code @Cacheable}
     * metodunun dışında uygulanmalı ya da önbellek anahtarına rol/kapsam (role/scope) dahil edilmelidir.
     *
     * @param id getirilecek etkinliğin UUID'si
     * @return bulunan etkinliğin rol-bağımsız yanıt DTO'su
     */
    @Override
    @Cacheable(value = "events", key = "#id")
    @Transactional(readOnly = true)
    public EventResponseDto getEventById(UUID id) {
        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", id.toString()));
        return eventMapper.toResponseDto(event);
    }

    /**
     * Tüm aktif etkinlikleri sayfalı getirir.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<EventResponseDto> getAllEvents(Pageable pageable) {
        return eventRepository.findAll(pageable)
                .map(eventMapper::toResponseDto);
    }

    /**
     * Dinamik filtre kriterlerine göre etkinlikleri Criteria API Specification ile sayfalı sorgular.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<EventResponseDto> searchEvents(EventFilterRequestDto filter, Pageable pageable) {
        Specification<Event> spec = EventSpecification.filterBy(filter);
        return eventRepository.findAll(spec, pageable)
                .map(eventMapper::toResponseDto);
    }

    /**
     * Etkinlik statüsünü durum makinesi (State Pattern) kurallarına göre günceller.
     *
     * <p><b>Güvenlik ve İş Kuralları:</b>
     * <ul>
     *   <li>SUSPENDED durumundaki bir etkinliğin tekrar PUBLISHED durumuna getirilmesi (resume)
     *       yalnızca sistem yöneticisinin (ADMIN) yetkisindedir. Aksi halde fail-secure olarak
     *       {@link MessageType#ACCESS_DENIED} fırlatılır.</li>
     *   <li>Etkinliğin durum geçişleri (publish, suspend, resume, cancel, complete) doğrudan
     *       {@link com.eyyupcankat.ticketreservation.event.state.EventState} üzerinden tetiklenir.</li>
     * </ul>
     */
    @Override
    @CacheEvict(value = "events", key = "#id")
    @Transactional
    public EventResponseDto updateEventStatus(UUID id, EventStatusChangeRequestDto requestDto) {
        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", id.toString()));

        EventStatus targetStatus = requestDto.getTargetStatus();
        EventStatus currentStatus = event.getStatus();

        // Güvenlik Kuralı: SUSPENDED -> PUBLISHED geçişi yalnızca ADMIN tarafından yapılabilir
        if (EventStatus.SUSPENDED.equals(currentStatus) && EventStatus.PUBLISHED.equals(targetStatus)) {
            User currentUser = securityService.getAuthenticatedUser();
            if (!Role.ADMIN.equals(currentUser.getRole())) {
                log.warn("Fail-Secure: User [{}] with role [{}] attempted to resume SUSPENDED event [{}]",
                        currentUser.getEmail(), currentUser.getRole(), id);
                throw new BaseException(MessageType.ACCESS_DENIED);
            }
        }

        switch (targetStatus) {
            case PUBLISHED -> {
                if (EventStatus.SUSPENDED.equals(currentStatus)) {
                    event.resume();
                } else {
                    event.publish();
                }
            }
            case SUSPENDED -> event.suspend(requestDto.getReason());
            case CANCELLED -> event.cancel(requestDto.getReason());
            case COMPLETED -> event.complete();
            case DRAFT -> throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, currentStatus, targetStatus);
        }

        Event saved = eventRepository.save(event);
        log.info("Event status updated id=[{}] oldStatus=[{}] newStatus=[{}]", id, currentStatus, saved.getStatus());
        return eventMapper.toResponseDto(saved);
    }

    /**
     * Etkinlik statüsünü günceller (Kolaylık / geriye dönük uyumluluk metodu).
     *
     * <p><b>Spring AOP Self-Invocation Koruması:</b>
     * Bu overload sınıf içi {@code this.updateEventStatus(...)} çağrısı yaptığı için Spring AOP
     * proxy'si atlanır ve iç metottaki {@code @CacheEvict} tetiklenmez. Bu nedenle {@code @CacheEvict}
     * her iki overload üzerine de açıkça eklenmiştir.
     *
     * @param id     etkinlik UUID
     * @param status yeni statü
     * @return güncellenmiş etkinliğin DTO'su
     */
    @Override
    @CacheEvict(value = "events", key = "#id")
    @Transactional
    public EventResponseDto updateEventStatus(UUID id, EventStatus status) {
        return updateEventStatus(id, EventStatusChangeRequestDto.builder().targetStatus(status).build());
    }

    /**
     * Etkinliği soft-delete yapar ve {@code events} önbelleğinden ilgili kaydı temizler.
     * JPA delete() çağrısı @SQLDelete ile UPDATE is_deleted=true'ya dönüştürülür.
     */
    @Override
    @CacheEvict(value = "events", key = "#id")
    @Transactional
    public void deleteEvent(UUID id) {
        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", id.toString()));
        eventRepository.delete(event);
        log.info("Event soft-deleted with id=[{}]", id);
    }

    /**
     * Etkinliği onaylar (is_verified = true).
     *
     * <p><b>Mimarideki Rolü ve Neden Var?</b>
     * Organizatörler etkinlik oluşturduklarında etkinlik varsayılan olarak doğrulanmamış (is_verified=false)
     * statüde açılır. Son kullanıcılar etkinlik ararken (GET /events?isVerified=true) yalnızca onaylı
     * etkinlikleri süzerek güvenli alışveriş yapabilirler.
     * Admin bu metot aracılığıyla etkinliğin içeriğini ve kurallarını onaylar.
     *
     * <p><b>İş Akışı ve Hata Yönetimi:</b>
     * 1. ID ile etkinlik sorgulanır; bulunamazsa {@link MessageType#EVENT_NOT_FOUND} fırlatılır.
     * 2. Etkinliğin {@code isVerified} alanı {@code true} yapılır.
     * 3. Veritabanına kaydedilir ve {@code EventResponseDto} olarak dönülür.
     *
     * @param id onaylanacak etkinliğin UUID değeri
     * @return güncellenmiş ve onaylanmış etkinlik DTO'su
     */
    @Override
    @CacheEvict(value = "events", key = "#id")
    @Transactional
    public EventResponseDto verifyEvent(UUID id) {
        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", id.toString()));

        event.setVerified(true);
        Event saved = eventRepository.save(event);
        log.info("Event verified successfully with id=[{}] name=[{}]", id, saved.getName());
        return eventMapper.toResponseDto(saved);
    }

    /**
     * Etkinlik bilgilerini günceller (PUT /api/v1/events/{id}).
     *
     * <p><b>İş Kuralları ve Doğrulamalar:</b>
     * 1. Etkinlik mevcut mu? (Bulunamazsa EVENT_NOT_FOUND)
     * 2. İptal edilmiş mi? CANCELLED durumundaki etkinlik güncellenemez (EVENT_ALREADY_CANCELLED).
     * 3. Tarih kontrolü: Etkinlik tarihi geçmişte olamaz (EVENT_DATE_IN_PAST).
     * 4. Mekan kontrolü: Belirtilen venueId sistemde mevcut olmalıdır (VENUE_NOT_FOUND).
     *    Mekan bilgileri (venueName, venueAddress) entity'ye mühürlenir.
     * 5. Güncelleme kaydedilir ve yanıt DTO'su dönülür.
     *
     * @param id         güncellenecek etkinlik UUID
     * @param requestDto güncellenecek etkinlik bilgileri
     * @return güncellenmiş etkinlik yanıt DTO'su
     */
    @Override
    @CacheEvict(value = "events", key = "#id")
    @Transactional
    public EventResponseDto updateEvent(UUID id, EventUpdateRequestDto requestDto) {
        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", id.toString()));

        // İş Kuralı: CANCELLED etkinlik güncellenemez
        if (event.getStatus() == EventStatus.CANCELLED) {
            throw new BaseException(MessageType.EVENT_ALREADY_CANCELLED, id.toString());
        }

        // İş Kuralı: Tarih geçmişte mi?
        if (requestDto.getDate() != null && requestDto.getDate().isBefore(LocalDateTime.now())) {
            throw new BaseException(MessageType.EVENT_DATE_IN_PAST, requestDto.getDate().toString());
        }

        // İş Kuralı: Mekan var mı?
        Venue venue = venueRepository.findById(requestDto.getVenueId())
                .orElseThrow(() -> new BaseException(MessageType.VENUE_NOT_FOUND, "id", requestDto.getVenueId().toString()));

        // İş Kuralı: Mekan zaman çakışması (Zero-Admin Conflict Engine - kendini hariç tutarak)
        boolean hasConflict = eventRepository.existsConflictingEvents(
                venue.getId(),
                requestDto.getDate(),
                requestDto.getEndDate(),
                id
        );
        if (hasConflict) {
            log.warn("Fail-Secure: Venue conflict detected on update for event=[{}] at venue=[{}] between [{}] and [{}]",
                    id, venue.getId(), requestDto.getDate(), requestDto.getEndDate());
            throw new BaseException(
                    MessageType.VENUE_ALREADY_BOOKED,
                    venue.getId().toString(),
                    requestDto.getDate().toString(),
                    requestDto.getEndDate().toString()
            );
        }

        event.setName(requestDto.getName());
        event.setDate(requestDto.getDate());
        event.setEndDate(requestDto.getEndDate());
        event.setEventDetails(requestDto.getEventDetails());
        event.setVenueId(venue.getId());
        event.setVenueName(venue.getName());
        event.setVenueAddress(venue.getAddress());

        Event saved = eventRepository.save(event);
        log.info("Event updated successfully with id=[{}] name=[{}] venue=[{}]", saved.getId(), saved.getName(), venue.getName());
        return eventMapper.toResponseDto(saved);
    }

    /**
     * Topluluk/fraud şikayet eşiği aşıldığında etkinliği otomatik olarak askıya alır (Fail-Secure)
     * ve {@code events} önbelleğindeki ilgili kaydı temizler.
     *
     * <p><b>Mimarideki Rolü ve Akış:</b>
     * <ol>
     *   <li>Etkinlik veritabanından sorgulanır; bulunamazsa {@link MessageType#EVENT_NOT_FOUND} fırlatılır.</li>
     *   <li>Etkinlik yalnızca {@link EventStatus#PUBLISHED} durumundaysa State Pattern aracılığıyla
     *       {@code event.suspend(reason)} çağrılır, veritabanına kaydedilir ve kritik uyarı loglanır.</li>
     *   <li>{@code @CacheEvict(value = "events", key = "#eventId")} sayesinde transaction commit
     *       edildikten hemen sonra Redis'teki bayat etkinlik DTO'su temizlenir; böylece bilet satın
     *       alma veya detay sorgularında eski {@code PUBLISHED} statüsünün önbellekten dönmesi önlenir.</li>
     * </ol>
     *
     * @param eventId askıya alınacak etkinliğin UUID'si
     * @param reason  otomatik askıya alma gerekçesi
     */
    @Override
    @CacheEvict(value = "events", key = "#eventId")
    @Transactional
    public void suspendEventForFraud(UUID eventId, String reason) {
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", eventId.toString()));

        if (EventStatus.PUBLISHED.equals(event.getStatus())) {
            event.suspend(reason);
            eventRepository.save(event);
            log.warn("FAIL-SECURE AUTO-SUSPENSION TRIGGERED: Event [{}] ('{}') suspended. Reason: {}",
                    eventId, event.getName(), reason);
        }
    }
}

