package com.eyyupcankat.ticketreservation.venue.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.venue.dto.VenueCreateRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueResponseDto;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import com.eyyupcankat.ticketreservation.venue.mapper.VenueMapper;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * VenueService'in production implementasyonu.
 *
 * <p>SRP: Yalnızca Venue iş mantığını yönetir. Repository ve mapper katmanları izole edilmiştir.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VenueServiceImpl implements VenueService {

    private final VenueRepository venueRepository;
    private final VenueMapper venueMapper;

    /**
     * Yeni mekan kaydeder.
     *
     * <p>İş Kuralı: Aynı isimde (case-insensitive) başka bir mekan varsa,
     * kullanıcıya anlamlı bir hata mesajı dönülür.
     * DATA_INTEGRITY_VIOLATION kullanılır çünkü mekan adı DB düzeyinde de unique olabilir.
     */
    @Override
    @Transactional
    public VenueResponseDto createVenue(VenueCreateRequestDto requestDto) {
        if (venueRepository.existsByNameIgnoreCase(requestDto.getName())) {
            throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION,
                    "Venue with name '" + requestDto.getName() + "' already exists.");
        }
        Venue venue = venueMapper.toEntity(requestDto);
        Venue saved = venueRepository.save(venue);
        log.info("Venue created with id=[{}] name=[{}]", saved.getId(), saved.getName());
        return venueMapper.toResponseDto(saved);
    }

    /**
     * ID ile mekan getirir.
     *
     * <p>Soft-delete edilmiş mekanlar @SQLRestriction sayesinde otomatik filtrelenmiş
     * olduğundan Optional boş gelir ve GENERAL_EXCEPTION fırlatılır.
     * Not: İleride MessageType'a VENUE_NOT_FOUND eklendiğinde güncellenir.
     */
    @Override
    @Transactional(readOnly = true)
    public VenueResponseDto getVenueById(UUID id) {
        Venue venue = venueRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.GENERAL_EXCEPTION));
        return venueMapper.toResponseDto(venue);
    }

    /**
     * Şehre göre mekanları sayfalı getirir.
     * Case-insensitive arama ile "istanbul", "İstanbul" gibi varyantlar eşleşir.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<VenueResponseDto> getVenuesByCity(String city, Pageable pageable) {
        return venueRepository.findByCityIgnoreCase(city, pageable)
                .map(venueMapper::toResponseDto);
    }

    /**
     * Tüm aktif mekanları sayfalı getirir.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<VenueResponseDto> getAllVenues(Pageable pageable) {
        return venueRepository.findAll(pageable)
                .map(venueMapper::toResponseDto);
    }

    /**
     * Mekanı soft-delete yapar.
     * @SQLDelete sayesinde fiziksel silme yerine is_deleted=true set edilir.
     */
    @Override
    @Transactional
    public void deleteVenue(UUID id) {
        Venue venue = venueRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.GENERAL_EXCEPTION));
        venueRepository.delete(venue);
        log.info("Venue soft-deleted with id=[{}]", id);
    }
}

