package com.eyyupcankat.ticketreservation.venue.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapResponseDto;
import com.eyyupcankat.ticketreservation.venue.entity.MongoVenueSeatMap;
import com.eyyupcankat.ticketreservation.venue.mapper.VenueMapper;
import com.eyyupcankat.ticketreservation.venue.repository.MongoVenueMapRepository;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Production implementation of {@link VenueSeatMapService}.
 *
 * <p>SRP: Yalnızca MongoDB salon krokisi iş mantığını yürütür.
 * Polyglot Persistence: PostgreSQL (Venue) varlığını teyit eder,
 * kroki verisini ise NoSQL (MongoDB) üzerinden yönetir.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VenueSeatMapServiceImpl implements VenueSeatMapService {

    private final MongoVenueMapRepository mongoVenueMapRepository;
    private final VenueRepository venueRepository;
    private final VenueMapper venueMapper;

    /**
     * Salon krokisini kaydeder veya günceller (Upsert).
     */
    @Override
    @Transactional(readOnly = true)
    public VenueSeatMapResponseDto saveOrUpdateSeatMap(UUID venueId, VenueSeatMapRequestDto requestDto) {
        // 1. PostgreSQL mekan kontrolü (Mekan var mı?)
        verifyVenueExists(venueId);

        // 2. MongoDB mevcudiyet kontrolü (Upsert mantığı)
        MongoVenueSeatMap seatMap = mongoVenueMapRepository.findByVenueId(venueId)
                .map(existing -> {
                    existing.setLayoutJson(requestDto.getLayoutJson());
                    log.info("Updating existing seat map in MongoDB for venueId=[{}]", venueId);
                    return existing;
                })
                .orElseGet(() -> {
                    log.info("Creating new seat map in MongoDB for venueId=[{}]", venueId);
                    return MongoVenueSeatMap.builder()
                            .venueId(venueId)
                            .layoutJson(requestDto.getLayoutJson())
                            .build();
                });

        MongoVenueSeatMap saved = mongoVenueMapRepository.save(seatMap);
        log.info("Seat map successfully persisted in MongoDB with id=[{}] for venueId=[{}]", saved.getId(), venueId);

        return venueMapper.toSeatMapResponseDto(saved);
    }

    /**
     * Belirtilen mekana ait salon krokisini getirir.
     */
    @Override
    @Transactional(readOnly = true)
    public VenueSeatMapResponseDto getSeatMapByVenueId(UUID venueId) {
        // 1. Mekan kontrolü
        verifyVenueExists(venueId);

        // 2. MongoDB kroki kontrolü
        MongoVenueSeatMap seatMap = mongoVenueMapRepository.findByVenueId(venueId)
                .orElseThrow(() -> new BaseException(MessageType.VENUE_SEAT_MAP_NOT_FOUND, venueId.toString()));

        return venueMapper.toSeatMapResponseDto(seatMap);
    }

    /**
     * Belirtilen mekana ait salon krokisini siler.
     */
    @Override
    @Transactional(readOnly = true)
    public void deleteSeatMapByVenueId(UUID venueId) {
        verifyVenueExists(venueId);

        MongoVenueSeatMap seatMap = mongoVenueMapRepository.findByVenueId(venueId)
                .orElseThrow(() -> new BaseException(MessageType.VENUE_SEAT_MAP_NOT_FOUND, venueId.toString()));

        mongoVenueMapRepository.delete(seatMap);
        log.info("Seat map deleted from MongoDB for venueId=[{}]", venueId);
    }

    private void verifyVenueExists(UUID venueId) {
        if (!venueRepository.existsById(venueId)) {
            throw new BaseException(MessageType.VENUE_NOT_FOUND, "id", venueId.toString());
        }
    }
}

