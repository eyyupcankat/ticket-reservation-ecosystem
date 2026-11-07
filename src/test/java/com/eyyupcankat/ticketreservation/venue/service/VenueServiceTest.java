package com.eyyupcankat.ticketreservation.venue.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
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
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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

    @Mock
    private SecurityService securityService;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private VenueServiceImpl venueService;

    private UUID venueId;
    private UUID adminId;
    private UUID organizerId;
    private User adminUser;
    private User organizerUser;
    private Venue venueEntity;
    private VenueResponseDto venueResponseDto;
    private VenueCreateRequestDto createRequestDto;

    @BeforeEach
    void setUp() {
        venueId = UUID.randomUUID();
        adminId = UUID.randomUUID();
        organizerId = UUID.randomUUID();

        adminUser = User.builder().email("admin@test.com").role(Role.ADMIN).build();
        adminUser.setId(adminId);

        organizerUser = User.builder().email("org@test.com").role(Role.ORGANIZER).build();
        organizerUser.setId(organizerId);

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
    @DisplayName("createVenue: Admin için global mekanlar arasında adres çakışması yoksa mekan oluşturulur")
    void createVenue_WhenAdminAndAddressIsUnique_ShouldCreateAndReturnDto() {
        // GIVEN
        given(securityService.getAuthenticatedUser()).willReturn(adminUser);
        given(userRepository.findByRole(Role.ADMIN)).willReturn(List.of(adminUser));
        given(venueRepository.existsByCityIgnoreCaseAndAddressIgnoreCaseAndCreatedByIn(any(), any(), any()))
                .willReturn(false);
        given(venueMapper.toEntity(createRequestDto)).willReturn(venueEntity);
        given(venueRepository.save(venueEntity)).willReturn(venueEntity);
        given(venueMapper.toResponseDto(venueEntity)).willReturn(venueResponseDto);

        // WHEN
        VenueResponseDto result = venueService.createVenue(createRequestDto);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getName()).isEqualTo("Zorlu PSM");
        assertThat(result.getCity()).isEqualTo("Istanbul");

        verify(venueRepository).save(venueEntity);
    }

    @Test
    @DisplayName("createVenue: Admin için global mekanlarda aynı adres varsa DATA_INTEGRITY_VIOLATION fırlatılır")
    void createVenue_WhenAdminAndAddressAlreadyExists_ShouldThrowBaseException() {
        // GIVEN
        given(securityService.getAuthenticatedUser()).willReturn(adminUser);
        given(userRepository.findByRole(Role.ADMIN)).willReturn(List.of(adminUser));
        given(venueRepository.existsByCityIgnoreCaseAndAddressIgnoreCaseAndCreatedByIn(any(), any(), any()))
                .willReturn(true);

        // WHEN + THEN
        assertThatThrownBy(() -> venueService.createVenue(createRequestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.DATA_INTEGRITY_VIOLATION));

        verify(venueRepository, never()).save(any());
    }

    @Test
    @DisplayName("createVenue: Organizatör için global veya kendi mekanları arasında aynı adres varsa DATA_INTEGRITY_VIOLATION fırlatılır")
    void createVenue_WhenOrganizerAndAddressAlreadyExists_ShouldThrowBaseException() {
        // GIVEN
        given(securityService.getAuthenticatedUser()).willReturn(organizerUser);
        given(userRepository.findByRole(Role.ADMIN)).willReturn(List.of(adminUser));
        given(venueRepository.existsByCityIgnoreCaseAndAddressIgnoreCaseAndCreatedByIn(any(), any(), any()))
                .willReturn(true);

        // WHEN + THEN
        assertThatThrownBy(() -> venueService.createVenue(createRequestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.DATA_INTEGRITY_VIOLATION));

        verify(venueRepository, never()).save(any());
    }

    // ─── getVenueById
    // ─────────────────────────────────────────────────────────────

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
    @DisplayName("getVenueById: Olmayan ID ile VENUE_NOT_FOUND fırlatılır")
    void getVenueById_WhenVenueNotFound_ShouldThrowBaseException() {
        // GIVEN
        given(venueRepository.findById(venueId)).willReturn(Optional.empty());

        // WHEN + THEN
        assertThatThrownBy(() -> venueService.getVenueById(venueId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.VENUE_NOT_FOUND));
    }

    // ─── getVenues
    // ────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("getVenues: Çoklu kiracı (multi-tenant) görünürlük filtresiyle mekanlar sayfalı listelenir")
    void getVenues_ShouldReturnPagedDtos() {
        // GIVEN
        PageRequest pageable = PageRequest.of(0, 10);
        Page<Venue> venuePage = new PageImpl<>(List.of(venueEntity), pageable, 1);

        given(userRepository.findByRole(Role.ADMIN)).willReturn(List.of(adminUser));
        given(venueRepository.findAll(any(Specification.class), eq(pageable))).willReturn(venuePage);
        given(venueMapper.toResponseDto(venueEntity)).willReturn(venueResponseDto);

        // WHEN
        Page<VenueResponseDto> result = venueService.getVenues(null, "Istanbul", pageable);

        // THEN
        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getContent().get(0).getName()).isEqualTo("Zorlu PSM");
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

        verify(venueRepository, never()).delete(any(Venue.class));
    }
}
