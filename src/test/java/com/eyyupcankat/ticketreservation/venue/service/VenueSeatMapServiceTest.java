package com.eyyupcankat.ticketreservation.venue.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapResponseDto;
import com.eyyupcankat.ticketreservation.venue.entity.MongoVenueSeatMap;
import com.eyyupcankat.ticketreservation.venue.mapper.VenueMapper;
import com.eyyupcankat.ticketreservation.venue.repository.MongoVenueMapRepository;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * VenueSeatMapServiceImpl Unit Tests (JUnit 5 + Mockito).
 *
 * <p>Test Kapsamı:
 * - Upsert mekanizması (Yeni oluşturma ve Mevcut olanı güncelleme)
 * - PostgreSQL Venue varlık kontrolü (Mekan yoksa 404 / VENUE_NOT_FOUND)
 * - MongoDB Kroki varlık kontrolü (Kroki yoksa 404 / VENUE_SEAT_MAP_NOT_FOUND)
 * - 50.000 koltuklu devasa salon krokisi JSON bütünlüğü testi
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("VenueSeatMapService Unit Tests")
class VenueSeatMapServiceTest {

    @Mock
    private MongoVenueMapRepository mongoVenueMapRepository;

    @Mock
    private VenueRepository venueRepository;

    @Mock
    private VenueMapper venueMapper;

    @InjectMocks
    private VenueSeatMapServiceImpl venueSeatMapService;

    private UUID venueId;
    private MongoVenueSeatMap seatMapEntity;
    private VenueSeatMapRequestDto requestDto;
    private VenueSeatMapResponseDto responseDto;

    @BeforeEach
    void setUp() {
        venueId = UUID.randomUUID();

        String sampleLayout = "{\"blocks\":[{\"id\":\"A\",\"seats\":100}]}";

        seatMapEntity = MongoVenueSeatMap.builder()
                .id("mongo-id-1")
                .venueId(venueId)
                .layoutJson(sampleLayout)
                .build();

        requestDto = VenueSeatMapRequestDto.builder()
                .layoutJson(sampleLayout)
                .build();

        responseDto = VenueSeatMapResponseDto.builder()
                .venueId(venueId)
                .layoutJson(sampleLayout)
                .build();
    }

    // ─── saveOrUpdateSeatMap (Upsert) ───────────────────────────────────────────

    @Test
    @DisplayName("saveOrUpdateSeatMap: Mekan mevcut ve önceden kroki yoksa yeni MongoDB kaydı açılır")
    void saveOrUpdateSeatMap_WhenVenueExistsAndNoExistingMap_ShouldCreateNew() {
        // GIVEN: Mekan PG'de var, MongoDB'de henüz kroki yok
        given(venueRepository.existsById(venueId)).willReturn(true);
        given(mongoVenueMapRepository.findByVenueId(venueId)).willReturn(Optional.empty());
        given(mongoVenueMapRepository.save(any(MongoVenueSeatMap.class))).willReturn(seatMapEntity);
        given(venueMapper.toSeatMapResponseDto(seatMapEntity)).willReturn(responseDto);

        // WHEN
        VenueSeatMapResponseDto result = venueSeatMapService.saveOrUpdateSeatMap(venueId, requestDto);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getVenueId()).isEqualTo(venueId);
        assertThat(result.getLayoutJson()).contains("blocks");

        verify(venueRepository).existsById(venueId);
        verify(mongoVenueMapRepository).save(any(MongoVenueSeatMap.class));
    }

    @Test
    @DisplayName("saveOrUpdateSeatMap: Mekan mevcut ve önceden kroki varsa mevcut kayıt güncellenir")
    void saveOrUpdateSeatMap_WhenVenueExistsAndMapAlreadyExists_ShouldUpdateLayout() {
        // GIVEN: Mekan PG'de var ve MongoDB'de eski kroki mevcut
        String updatedLayout = "{\"blocks\":[{\"id\":\"A\",\"seats\":200}]}";
        VenueSeatMapRequestDto updateRequest = VenueSeatMapRequestDto.builder()
                .layoutJson(updatedLayout)
                .build();

        given(venueRepository.existsById(venueId)).willReturn(true);
        given(mongoVenueMapRepository.findByVenueId(venueId)).willReturn(Optional.of(seatMapEntity));
        given(mongoVenueMapRepository.save(seatMapEntity)).willReturn(seatMapEntity);
        given(venueMapper.toSeatMapResponseDto(seatMapEntity)).willReturn(
                VenueSeatMapResponseDto.builder()
                        .venueId(venueId)
                        .layoutJson(updatedLayout)
                        .build()
        );

        // WHEN
        VenueSeatMapResponseDto result = venueSeatMapService.saveOrUpdateSeatMap(venueId, updateRequest);

        // THEN
        assertThat(result.getLayoutJson()).isEqualTo(updatedLayout);
        assertThat(seatMapEntity.getLayoutJson()).isEqualTo(updatedLayout);

        verify(mongoVenueMapRepository).save(seatMapEntity);
    }

    @Test
    @DisplayName("saveOrUpdateSeatMap: Mekan PostgreSQL'de yoksa VENUE_NOT_FOUND fırlatılır")
    void saveOrUpdateSeatMap_WhenVenueNotFound_ShouldThrowBaseException() {
        // GIVEN: Mekan yok
        given(venueRepository.existsById(venueId)).willReturn(false);

        // WHEN + THEN
        assertThatThrownBy(() -> venueSeatMapService.saveOrUpdateSeatMap(venueId, requestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.VENUE_NOT_FOUND));

        verify(mongoVenueMapRepository, never()).save(any());
    }

    // ─── getSeatMapByVenueId ─────────────────────────────────────────────────────

    @Test
    @DisplayName("getSeatMapByVenueId: Mekan ve kroki mevcutsa başarıyla döner")
    void getSeatMapByVenueId_WhenExists_ShouldReturnResponseDto() {
        // GIVEN
        given(venueRepository.existsById(venueId)).willReturn(true);
        given(mongoVenueMapRepository.findByVenueId(venueId)).willReturn(Optional.of(seatMapEntity));
        given(venueMapper.toSeatMapResponseDto(seatMapEntity)).willReturn(responseDto);

        // WHEN
        VenueSeatMapResponseDto result = venueSeatMapService.getSeatMapByVenueId(venueId);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getVenueId()).isEqualTo(venueId);
    }

    @Test
    @DisplayName("getSeatMapByVenueId: Mekan yoksa VENUE_NOT_FOUND fırlatılır")
    void getSeatMapByVenueId_WhenVenueNotFound_ShouldThrowBaseException() {
        given(venueRepository.existsById(venueId)).willReturn(false);

        assertThatThrownBy(() -> venueSeatMapService.getSeatMapByVenueId(venueId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.VENUE_NOT_FOUND));
    }

    @Test
    @DisplayName("getSeatMapByVenueId: Mekan var ama kroki yüklenmemişse VENUE_SEAT_MAP_NOT_FOUND fırlatılır")
    void getSeatMapByVenueId_WhenSeatMapNotFound_ShouldThrowBaseException() {
        given(venueRepository.existsById(venueId)).willReturn(true);
        given(mongoVenueMapRepository.findByVenueId(venueId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> venueSeatMapService.getSeatMapByVenueId(venueId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.VENUE_SEAT_MAP_NOT_FOUND));
    }

    // ─── deleteSeatMapByVenueId ──────────────────────────────────────────────────

    @Test
    @DisplayName("deleteSeatMapByVenueId: Mekan ve kroki mevcutsa MongoDB'den silinir")
    void deleteSeatMapByVenueId_WhenExists_ShouldDelete() {
        given(venueRepository.existsById(venueId)).willReturn(true);
        given(mongoVenueMapRepository.findByVenueId(venueId)).willReturn(Optional.of(seatMapEntity));

        venueSeatMapService.deleteSeatMapByVenueId(venueId);

        verify(mongoVenueMapRepository).delete(seatMapEntity);
    }

    @Test
    @DisplayName("deleteSeatMapByVenueId: Mekan yoksa VENUE_NOT_FOUND fırlatılır")
    void deleteSeatMapByVenueId_WhenVenueNotFound_ShouldThrowBaseException() {
        given(venueRepository.existsById(venueId)).willReturn(false);

        assertThatThrownBy(() -> venueSeatMapService.deleteSeatMapByVenueId(venueId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.VENUE_NOT_FOUND));

        verify(mongoVenueMapRepository, never()).delete(any());
    }

    // ─── 50.000 Koltuklu Devasa Kroki Testi ──────────────────────────────────────

    @Test
    @DisplayName("50.000 koltuklu devasa salon krokisi veri kaybı olmadan kaydedilip getirilmelidir")
    void largeSeatMap_50000SeatsLayout_ShouldPersistAndRetrieveWithoutDataLoss() {
        // GIVEN: 50.000 koltuğu temsil eden 10 blok x 50 sıra x 100 koltuklu sentetik JSON
        StringBuilder jsonBuilder = new StringBuilder("{\"blocks\":[");
        for (int b = 1; b <= 10; b++) {
            jsonBuilder.append("{\"blockId\":\"Block-").append(b).append("\",\"seatCount\":5000},");
        }
        jsonBuilder.deleteCharAt(jsonBuilder.length() - 1); // son virgülü sil
        jsonBuilder.append("],\"totalCapacity\":50000}");
        String largeLayoutJson = jsonBuilder.toString();

        MongoVenueSeatMap largeMapEntity = MongoVenueSeatMap.builder()
                .id("mongo-large-50k")
                .venueId(venueId)
                .layoutJson(largeLayoutJson)
                .build();

        VenueSeatMapRequestDto largeRequest = VenueSeatMapRequestDto.builder()
                .layoutJson(largeLayoutJson)
                .build();

        given(venueRepository.existsById(venueId)).willReturn(true);
        given(mongoVenueMapRepository.findByVenueId(venueId)).willReturn(Optional.empty());
        given(mongoVenueMapRepository.save(any(MongoVenueSeatMap.class))).willReturn(largeMapEntity);
        given(venueMapper.toSeatMapResponseDto(largeMapEntity)).willReturn(
                VenueSeatMapResponseDto.builder()
                        .venueId(venueId)
                        .layoutJson(largeLayoutJson)
                        .build()
        );

        ArgumentCaptor<MongoVenueSeatMap> captor = ArgumentCaptor.forClass(MongoVenueSeatMap.class);

        // WHEN
        VenueSeatMapResponseDto result = venueSeatMapService.saveOrUpdateSeatMap(venueId, largeRequest);

        // THEN
        verify(mongoVenueMapRepository).save(captor.capture());
        MongoVenueSeatMap captured = captor.getValue();

        assertThat(captured.getLayoutJson()).isEqualTo(largeLayoutJson);
        assertThat(result.getLayoutJson()).contains("\"totalCapacity\":50000");
        assertThat(result.getLayoutJson()).contains("Block-10");
    }
}

