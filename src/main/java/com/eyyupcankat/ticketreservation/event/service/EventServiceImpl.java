package com.eyyupcankat.ticketreservation.event.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.dto.EventCreateRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventFilterRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventResponseDto;
import com.eyyupcankat.ticketreservation.event.dto.EventUpdateRequestDto;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.mapper.EventMapper;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.event.specification.EventSpecification;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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

        Event event = eventMapper.toEntity(requestDto);
        event.setVenueName(venue.getName());
        event.setVenueAddress(venue.getAddress());

        Event saved = eventRepository.save(event);
        log.info("Event created with id=[{}] name=[{}] venue=[{}]", saved.getId(), saved.getName(), venue.getName());
        return eventMapper.toResponseDto(saved);
    }

    /**
     * ID ile etkinlik getirir.
     * Soft-delete edilmiş etkinlikler @SQLRestriction ile filtrelenmiş olduğundan
     * Optional boş gelir ve EVENT_NOT_FOUND fırlatılır.
     */
    @Override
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
     * Etkinlik statüsünü günceller.
     *
     * <p>İş Kuralı: Bir etkinlik CANCELLED statüsüne geçtikten sonra
     * başka bir statüye alınamaz. Bu kuralın ihlali EVENT_ALREADY_CANCELLED ile raporlanır.
     * "Find then modify" (dirty checking) pattern'ı: entity'yi JPA context'te değiştiririz,
     * transaction commit'te otomatik flush gerçekleşir, explicit save() gerekmez.
     */
    @Override
    @Transactional
    public EventResponseDto updateEventStatus(UUID id, EventStatus status) {
        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", id.toString()));

        // İş Kuralı: Zaten iptal edilmiş etkinlik değiştirilemez
        if (EventStatus.CANCELLED.equals(event.getStatus())) {
            throw new BaseException(MessageType.EVENT_ALREADY_CANCELLED, id.toString());
        }

        event.setStatus(status);
        // JPA dirty checking: status değiştiği için commit'te UPDATE sorgusu otomatik çalışır
        log.info("Event status updated id=[{}] newStatus=[{}]", id, status);
        return eventMapper.toResponseDto(event);
    }

    /**
     * Etkinliği soft-delete yapar.
     * JPA delete() çağrısı @SQLDelete ile UPDATE is_deleted=true'ya dönüştürülür.
     */
    @Override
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

        event.setName(requestDto.getName());
        event.setDate(requestDto.getDate());
        event.setEventDetails(requestDto.getEventDetails());
        event.setVenueId(venue.getId());
        event.setVenueName(venue.getName());
        event.setVenueAddress(venue.getAddress());

        Event saved = eventRepository.save(event);
        log.info("Event updated successfully with id=[{}] name=[{}] venue=[{}]", saved.getId(), saved.getName(), venue.getName());
        return eventMapper.toResponseDto(saved);
    }
}

