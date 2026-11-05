package com.eyyupcankat.ticketreservation.venue.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.venue.dto.VenueCreateRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueResponseDto;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import com.eyyupcankat.ticketreservation.venue.mapper.VenueMapper;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * VenueServiceImpl için JUnit 5 + Mockito Unit Testleri.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("VenueService Unit Tests")
class VenueServiceTest {

    @Mock
    private VenueRepository venueRepository;

    @Mock
    private VenueMapper venueMapper;

    @InjectMocks
    private VenueServiceImpl venueService;

    private UUID venueId;
    private Venue venueEntity;
    private VenueResponseDto venueResponseDto;
    private VenueCreateRequestDto createRequestDto;

    @BeforeEach
    void setUp() {
        venueId = UUID.randomUUID();

        venueEntity = Venue.builder()
                .name("Zorlu PSM")
                .city("Istanbul")
                .address("Zorlu Center, Besiktas, Istanbul")
                .build();
        venueEntity.setId(venueId);

        venueResponseDto = VenueResponseDto.builder()
                .id(venueId)
                .name("Zorlu PSM")
                .city("Istanbul")
                .address("Zorlu Center, Besiktas, Istanbul")
                .build();

        createRequestDto = VenueCreateRequestDto.builder()
                .name("Zorlu PSM")
                .city("Istanbul")
                .address("Zorlu Center, Besiktas, Istanbul")
                .build();
    }

    // ─── createVenue ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("createVenue: Benzersiz isimle mekan başarıyla oluşturulur")
    void createVenue_WhenNameIsUnique_ShouldCreateAndReturnDto() {
        // GIVEN
        given(venueRepository.existsByNameIgnoreCase("Zorlu PSM")).willReturn(false);
        given(venueMapper.toEntity(createRequestDto)).willReturn(venueEntity);
        given(venueRepository.save(venueEntity)).willReturn(venueEntity);
        given(venueMapper.toResponseDto(venueEntity)).willReturn(venueResponseDto);

        // WHEN
        VenueResponseDto result = venueService.createVenue(createRequestDto);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getName()).isEqualTo("Zorlu PSM");
        assertThat(result.getCity()).isEqualTo("Istanbul");

        verify(venueRepository).existsByNameIgnoreCase("Zorlu PSM");
        verify(venueRepository).save(venueEntity);
    }

    @Test
    @DisplayName("createVenue: Aynı isimde mekan varsa DATA_INTEGRITY_VIOLATION fırlatılır")
    void createVenue_WhenNameAlreadyExists_ShouldThrowBaseException() {
        // GIVEN: İsim zaten kullanımda
        given(venueRepository.existsByNameIgnoreCase("Zorlu PSM")).willReturn(true);

        // WHEN + THEN
        assertThatThrownBy(() -> venueService.createVenue(createRequestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.DATA_INTEGRITY_VIOLATION));

        verify(venueRepository, never()).save(any());
    }

    // ─── getVenueById ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("getVenueById: Mevcut ID ile mekan başarıyla getirilir")
    void getVenueById_WhenVenueExists_ShouldReturnDto() {
        // GIVEN
        given(venueRepository.findById(venueId)).willReturn(Optional.of(venueEntity));
        given(venueMapper.toResponseDto(venueEntity)).willReturn(venueResponseDto);

        // WHEN
        VenueResponseDto result = venueService.getVenueById(venueId);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo(venueId);
        assertThat(result.getName()).isEqualTo("Zorlu PSM");
    }

    @Test
    @DisplayName("getVenueById: Olmayan ID ile GENERAL_EXCEPTION fırlatılır")
    void getVenueById_WhenVenueNotFound_ShouldThrowBaseException() {
        // GIVEN
        given(venueRepository.findById(venueId)).willReturn(Optional.empty());

        // WHEN + THEN
        assertThatThrownBy(() -> venueService.getVenueById(venueId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.GENERAL_EXCEPTION));
    }

    // ─── getVenuesByCity ──────────────────────────────────────────────────────────

    @Test
    @DisplayName("getVenuesByCity: Şehre göre mekanlar sayfalı getirilir")
    void getVenuesByCity_ShouldReturnPagedDtos() {
        // GIVEN
        PageRequest pageable = PageRequest.of(0, 10);
        Page<Venue> venuePage = new PageImpl<>(List.of(venueEntity), pageable, 1);
        given(venueRepository.findByCityIgnoreCase("Istanbul", pageable)).willReturn(venuePage);
        given(venueMapper.toResponseDto(venueEntity)).willReturn(venueResponseDto);

        // WHEN
        Page<VenueResponseDto> result = venueService.getVenuesByCity("Istanbul", pageable);

        // THEN
        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getContent().get(0).getCity()).isEqualTo("Istanbul");
    }

    // ─── getAllVenues ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("getAllVenues: Tüm aktif mekanlar sayfalı listelenir")
    void getAllVenues_ShouldReturnPagedDtos() {
        // GIVEN
        PageRequest pageable = PageRequest.of(0, 10);
        Page<Venue> venuePage = new PageImpl<>(List.of(venueEntity), pageable, 1);
        given(venueRepository.findAll(pageable)).willReturn(venuePage);
        given(venueMapper.toResponseDto(venueEntity)).willReturn(venueResponseDto);

        // WHEN
        Page<VenueResponseDto> result = venueService.getAllVenues(pageable);

        // THEN
        assertThat(result.getTotalElements()).isEqualTo(1);
    }

    // ─── deleteVenue ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("deleteVenue: Mevcut ID ile mekan soft-delete edilir")
    void deleteVenue_WhenVenueExists_ShouldCallDelete() {
        // GIVEN
        given(venueRepository.findById(venueId)).willReturn(Optional.of(venueEntity));

        // WHEN
        venueService.deleteVenue(venueId);

        // THEN
        verify(venueRepository).findById(venueId);
        verify(venueRepository).delete(venueEntity);
    }

    @Test
    @DisplayName("deleteVenue: Olmayan ID ile GENERAL_EXCEPTION fırlatılır")
    void deleteVenue_WhenVenueNotFound_ShouldThrowBaseException() {
        // GIVEN
        given(venueRepository.findById(venueId)).willReturn(Optional.empty());

        // WHEN + THEN
        assertThatThrownBy(() -> venueService.deleteVenue(venueId))
                .isInstanceOf(BaseException.class);

        verify(venueRepository, never()).delete(any());
    }
}

