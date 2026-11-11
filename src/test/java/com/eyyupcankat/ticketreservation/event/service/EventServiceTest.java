package com.eyyupcankat.ticketreservation.event.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.event.dto.EventCreateRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventFilterRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventMetadataDto;
import com.eyyupcankat.ticketreservation.event.dto.EventResponseDto;
import com.eyyupcankat.ticketreservation.event.dto.EventUpdateRequestDto;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.mapper.EventMapper;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * EventServiceImpl için JUnit 5 + Mockito Unit Testleri.
 *
 * <p>
 * Kritik Test Senaryoları:
 * - Organizatör kullanıcı bulunamazsa kayıt yapılmaz.
 * - Geçmiş tarihli etkinlik oluşturulamaz.
 * - CANCELLED etkinlik tekrar aktive edilemez.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("EventService Unit Tests")
class EventServiceTest {

        @Mock
        private EventRepository eventRepository;

        @Mock
        private UserRepository userRepository;

        @Mock
        private VenueRepository venueRepository;

        @Mock
        private EventMapper eventMapper;

        @Mock
        private SecurityService securityService;

        @InjectMocks
        private EventServiceImpl eventService;

        private UUID eventId;
        private UUID organizerId;
        private UUID venueId;
        private User organizerEntity;
        private Venue venueEntity;
        private Event eventEntity;
        private EventResponseDto eventResponseDto;
        private EventCreateRequestDto createRequestDto;

        @BeforeEach
        void setUp() {
                eventId = UUID.randomUUID();
                organizerId = UUID.randomUUID();
                venueId = UUID.randomUUID();

                organizerEntity = User.builder()
                                .email("organizer@example.com")
                                .role(Role.ORGANIZER)
                                .build();
                organizerEntity.setId(organizerId);

                venueEntity = Venue.builder()
                                .name("Zorlu PSM")
                                .city("Istanbul")
                                .address("Besiktas, Istanbul")
                                .capacity(1000)
                                .build();
                venueEntity.setId(venueId);

                eventEntity = Event.builder()
                                .userId(organizerId)
                                .venueId(venueId)
                                .name("Rock Concert")
                                .date(LocalDateTime.now().plusDays(10))
                                .endDate(LocalDateTime.now().plusDays(10).plusHours(3))
                                .venueName("Zorlu PSM")
                                .venueAddress("Besiktas, Istanbul")
                                .status(EventStatus.DRAFT)
                                .build();
                eventEntity.setId(eventId);
                eventEntity.setCreatedAt(LocalDateTime.now());
                eventEntity.setUpdatedAt(LocalDateTime.now());

                eventResponseDto = EventResponseDto.builder()
                                .id(eventId)
                                .userId(organizerId)
                                .venueId(venueId)
                                .name("Rock Concert")
                                .venueName("Zorlu PSM")
                                .date(eventEntity.getDate())
                                .endDate(eventEntity.getEndDate())
                                .status(EventStatus.DRAFT)
                                .build();

                createRequestDto = EventCreateRequestDto.builder()
                                .userId(organizerId)
                                .venueId(venueId)
                                .name("Rock Concert")
                                .date(LocalDateTime.now().plusDays(10))
                                .endDate(LocalDateTime.now().plusDays(10).plusHours(3))
                                .status(EventStatus.DRAFT)
                                .build();
        }

        // ─── createEvent ─────────────────────────────────────────────────────────────

        @Test
        @DisplayName("createEvent: Geçerli organizatör, mekan ve gelecek tarihle etkinlik oluşturulur")
        void createEvent_WhenValidOrganizerAndFutureDate_ShouldCreateAndReturnDto() {
                // GIVEN
                given(userRepository.findById(organizerId)).willReturn(Optional.of(organizerEntity));
                given(venueRepository.findById(venueId)).willReturn(Optional.of(venueEntity));
                given(eventRepository.existsConflictingEvents(eq(venueId), any(), any(), isNull())).willReturn(false);
                given(eventMapper.toEntity(createRequestDto)).willReturn(eventEntity);
                given(eventRepository.save(eventEntity)).willReturn(eventEntity);
                given(eventMapper.toResponseDto(eventEntity)).willReturn(eventResponseDto);

                // WHEN
                EventResponseDto result = eventService.createEvent(createRequestDto);

                // THEN
                assertThat(result).isNotNull();
                assertThat(result.getName()).isEqualTo("Rock Concert");
                assertThat(result.getStatus()).isEqualTo(EventStatus.DRAFT);

                verify(userRepository).findById(organizerId);
                verify(venueRepository).findById(venueId);
                verify(eventRepository).save(eventEntity);
        }

        @Test
        @DisplayName("createEvent: Mekan bulunamazsa VENUE_NOT_FOUND fırlatılır")
        void createEvent_WhenVenueNotFound_ShouldThrowBaseException() {
                // GIVEN
                given(userRepository.findById(organizerId)).willReturn(Optional.of(organizerEntity));
                given(venueRepository.findById(venueId)).willReturn(Optional.empty());

                // WHEN + THEN
                assertThatThrownBy(() -> eventService.createEvent(createRequestDto))
                                .isInstanceOf(BaseException.class)
                                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                                                .isEqualTo(MessageType.VENUE_NOT_FOUND));

                verify(eventRepository, never()).save(any());
        }

        @Test
        @DisplayName("createEvent: Geçmiş tarihli etkinlik oluşturulursa EVENT_DATE_IN_PAST fırlatılır")
        void createEvent_WhenDateIsInPast_ShouldThrowBaseException() {
                // GIVEN: Geçmiş tarih
                EventCreateRequestDto pastDateRequest = EventCreateRequestDto.builder()
                                .userId(organizerId)
                                .venueId(venueId)
                                .name("Old Event")
                                .date(LocalDateTime.now().minusDays(1)) // Dün!
                                .build();

                // WHEN + THEN
                assertThatThrownBy(() -> eventService.createEvent(pastDateRequest))
                                .isInstanceOf(BaseException.class)
                                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                                                .isEqualTo(MessageType.EVENT_DATE_IN_PAST));

                verify(userRepository, never()).findById(any());
                verify(eventRepository, never()).save(any());
        }

        @Test
        @DisplayName("createEvent: Organizatör sistemde yoksa USER_NOT_FOUND fırlatılır")
        void createEvent_WhenOrganizerNotFound_ShouldThrowBaseException() {
                // GIVEN
                given(userRepository.findById(organizerId)).willReturn(Optional.empty());

                // WHEN + THEN
                assertThatThrownBy(() -> eventService.createEvent(createRequestDto))
                                .isInstanceOf(BaseException.class)
                                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                                                .isEqualTo(MessageType.USER_NOT_FOUND));

                verify(eventRepository, never()).save(any());
        }

        // ─── getEventById
        // ─────────────────────────────────────────────────────────────

        @Test
        @DisplayName("getEventById: Mevcut ID ile etkinlik başarıyla getirilir")
        void getEventById_WhenEventExists_ShouldReturnDto() {
                // GIVEN
                given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));
                given(eventMapper.toResponseDto(eventEntity)).willReturn(eventResponseDto);

                // WHEN
                EventResponseDto result = eventService.getEventById(eventId);

                // THEN
                assertThat(result).isNotNull();
                assertThat(result.getId()).isEqualTo(eventId);
        }

        @Test
        @DisplayName("getEventById: Olmayan ID ile EVENT_NOT_FOUND fırlatılır")
        void getEventById_WhenEventNotFound_ShouldThrowBaseException() {
                // GIVEN
                given(eventRepository.findById(eventId)).willReturn(Optional.empty());

                // WHEN + THEN
                assertThatThrownBy(() -> eventService.getEventById(eventId))
                                .isInstanceOf(BaseException.class)
                                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                                                .isEqualTo(MessageType.EVENT_NOT_FOUND));
        }

        // ─── updateEventStatus
        // ────────────────────────────────────────────────────────

        @Test
        @DisplayName("updateEventStatus: DRAFT etkinlik PUBLISHED statüsüne başarıyla geçirilir")
        void updateEventStatus_WhenEventIsNotCancelled_ShouldUpdateStatus() {
                // GIVEN
                eventEntity.setStatus(EventStatus.DRAFT);
                eventEntity.initEventState();
                given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));
                given(eventRepository.save(any(Event.class))).willReturn(eventEntity);
                given(eventMapper.toResponseDto(any())).willReturn(
                                EventResponseDto.builder().id(eventId).status(EventStatus.PUBLISHED).build());

                // WHEN
                EventResponseDto result = eventService.updateEventStatus(eventId, EventStatus.PUBLISHED);

                // THEN
                assertThat(result.getStatus()).isEqualTo(EventStatus.PUBLISHED);
                assertThat(eventEntity.getStatus()).isEqualTo(EventStatus.PUBLISHED);
        }

        @Test
        @DisplayName("updateEventStatus: CANCELLED etkinlik değiştirilemez → INVALID_EVENT_STATE_TRANSITION")
        void updateEventStatus_WhenEventIsCancelled_ShouldThrowBaseException() {
                // GIVEN: Etkinlik zaten iptal edilmiş
                eventEntity.setStatus(EventStatus.CANCELLED);
                eventEntity.initEventState();
                given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));

                // WHEN + THEN
                assertThatThrownBy(() -> eventService.updateEventStatus(eventId, EventStatus.PUBLISHED))
                                .isInstanceOf(BaseException.class)
                                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                                                .isEqualTo(MessageType.INVALID_EVENT_STATE_TRANSITION));
        }

        // ─── getAllEvents
        // ─────────────────────────────────────────────────────────────

        @Test
        @DisplayName("getAllEvents: Tüm etkinlikler sayfalı listelenir")
        void getAllEvents_ShouldReturnPagedDtos() {
                // GIVEN
                PageRequest pageable = PageRequest.of(0, 10);
                Page<Event> page = new PageImpl<>(List.of(eventEntity), pageable, 1);
                given(eventRepository.findAll(pageable)).willReturn(page);
                given(eventMapper.toResponseDto(eventEntity)).willReturn(eventResponseDto);

                // WHEN
                Page<EventResponseDto> result = eventService.getAllEvents(pageable);

                // THEN
                assertThat(result.getTotalElements()).isEqualTo(1);
                assertThat(result.getContent().get(0).getName()).isEqualTo("Rock Concert");
        }

        // ─── searchEvents
        // ─────────────────────────────────────────────────────────────

        @Test
        @DisplayName("searchEvents: Dinamik filtre ile repository.findAll(Specification, Pageable) çağrılır ve DTO haritalanır")
        void searchEvents_ShouldDelegateToRepositoryAndReturnPagedDtos() {
                // GIVEN
                PageRequest pageable = PageRequest.of(0, 10);
                EventFilterRequestDto filter = EventFilterRequestDto.builder()
                                .name("Rock")
                                .status(EventStatus.PUBLISHED)
                                .build();
                Page<Event> page = new PageImpl<>(List.of(eventEntity), pageable, 1);
                given(eventRepository.findAll(any(Specification.class), eq(pageable))).willReturn(page);
                given(eventMapper.toResponseDto(eventEntity)).willReturn(eventResponseDto);

                // WHEN
                Page<EventResponseDto> result = eventService.searchEvents(filter, pageable);

                // THEN
                assertThat(result.getTotalElements()).isEqualTo(1);
                assertThat(result.getContent().get(0).getName()).isEqualTo("Rock Concert");
                verify(eventRepository).findAll(any(Specification.class), eq(pageable));
        }

        // ─── deleteEvent ─────────────────────────────────────────────────────────────

        @Test
        @DisplayName("deleteEvent: Mevcut ID ile etkinlik soft-delete edilir")
        void deleteEvent_WhenEventExists_ShouldCallDelete() {
                // GIVEN
                given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));

                // WHEN
                eventService.deleteEvent(eventId);

                // THEN
                verify(eventRepository).delete(eventEntity);
        }

        @Test
        @DisplayName("deleteEvent: Olmayan ID ile EVENT_NOT_FOUND fırlatılır")
        void deleteEvent_WhenEventNotFound_ShouldThrowBaseException() {
                // GIVEN
                given(eventRepository.findById(eventId)).willReturn(Optional.empty());

                // WHEN + THEN
                assertThatThrownBy(() -> eventService.deleteEvent(eventId))
                                .isInstanceOf(BaseException.class)
                                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                                                .isEqualTo(MessageType.EVENT_NOT_FOUND));

                verify(eventRepository, never()).delete(any(Event.class));
        }

        // ─── verifyEvent ─────────────────────────────────────────────────────────────

        @Test
        @DisplayName("verifyEvent: Mevcut etkinlik başarıyla onaylanır ve isVerified=true döner")
        void verifyEvent_WhenEventExists_ShouldSetVerifiedTrueAndReturnDto() {
                // GIVEN
                eventEntity.setVerified(false);
                Event verifiedEvent = Event.builder()
                                .userId(organizerId)
                                .venueId(venueId)
                                .name("Rock Concert")
                                .date(eventEntity.getDate())
                                .venueName("Zorlu PSM")
                                .venueAddress("Besiktas, Istanbul")
                                .status(EventStatus.DRAFT)
                                .isVerified(true)
                                .build();
                verifiedEvent.setId(eventId);

                EventResponseDto verifiedResponse = EventResponseDto.builder()
                                .id(eventId)
                                .userId(organizerId)
                                .venueId(venueId)
                                .name("Rock Concert")
                                .venueName("Zorlu PSM")
                                .status(EventStatus.DRAFT)
                                .isVerified(true)
                                .build();

                given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));
                given(eventRepository.save(eventEntity)).willReturn(verifiedEvent);
                given(eventMapper.toResponseDto(verifiedEvent)).willReturn(verifiedResponse);

                // WHEN
                EventResponseDto result = eventService.verifyEvent(eventId);

                // THEN
                assertThat(result).isNotNull();
                assertThat(result.isVerified()).isTrue();
                assertThat(eventEntity.isVerified()).isTrue();

                verify(eventRepository).findById(eventId);
                verify(eventRepository).save(eventEntity);
        }

        @Test
        @DisplayName("verifyEvent: Olmayan ID ile EVENT_NOT_FOUND fırlatılır")
        void verifyEvent_WhenEventNotFound_ShouldThrowBaseException() {
                // GIVEN
                given(eventRepository.findById(eventId)).willReturn(Optional.empty());

                // WHEN + THEN
                assertThatThrownBy(() -> eventService.verifyEvent(eventId))
                                .isInstanceOf(BaseException.class)
                                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                                                .isEqualTo(MessageType.EVENT_NOT_FOUND));

                verify(eventRepository, never()).save(any());
        }

        @Test
        @DisplayName("createEvent: Onaysız organizatör de etkinlik oluşturabilir (isVerified=false olarak açılır)")
        void createEvent_WhenOrganizerIsNotVerified_ShouldCreateEventWithVerifiedFalse() {
                // GIVEN: Organizatörün hesabı henüz onaylanmamış
                organizerEntity.setVerified(false);

                given(userRepository.findById(organizerId)).willReturn(Optional.of(organizerEntity));
                given(venueRepository.findById(venueId)).willReturn(Optional.of(venueEntity));
                given(eventRepository.existsConflictingEvents(eq(venueId), any(), any(), isNull())).willReturn(false);
                given(eventMapper.toEntity(createRequestDto)).willReturn(eventEntity);
                given(eventRepository.save(eventEntity)).willReturn(eventEntity);
                given(eventMapper.toResponseDto(eventEntity)).willReturn(eventResponseDto);

                // WHEN
                EventResponseDto result = eventService.createEvent(createRequestDto);

                // THEN: Etkinlik başarıyla oluşturulur ve isVerified varsayılan false kalır
                assertThat(result).isNotNull();
                assertThat(result.isVerified()).isFalse();

                verify(userRepository).findById(organizerId);
                verify(venueRepository).findById(venueId);
                verify(eventRepository).save(eventEntity);
        }

        // ─── updateEvent ────────────────────────────────────────────────────────────

        @Test
        @DisplayName("updateEvent: Geçerli bilgilerle etkinlik başarıyla güncellenir")
        void updateEvent_WhenValidRequest_ShouldUpdateAndReturnDto() {
                UUID newVenueId = UUID.randomUUID();
                Venue newVenue = Venue.builder()
                                .name("New Venue")
                                .city("İzmir")
                                .address("Kordon")
                                .build();
                newVenue.setId(newVenueId);

                EventUpdateRequestDto updateDto = EventUpdateRequestDto.builder()
                                .name("Updated Rock Festival")
                                .date(LocalDateTime.now().plusDays(10))
                                .endDate(LocalDateTime.now().plusDays(10).plusHours(3))
                                .eventDetails(EventMetadataDto.builder().artists(List.of("Scorpions")).build())
                                .venueId(newVenueId)
                                .build();

                EventResponseDto updatedResponseDto = EventResponseDto.builder()
                                .id(eventId)
                                .name("Updated Rock Festival")
                                .date(updateDto.getDate())
                                .endDate(updateDto.getEndDate())
                                .venueName("New Venue")
                                .venueAddress("Kordon")
                                .build();

                given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));
                given(venueRepository.findById(newVenueId)).willReturn(Optional.of(newVenue));
                given(eventRepository.existsConflictingEvents(eq(newVenueId), any(), any(), eq(eventId))).willReturn(false);
                given(eventRepository.save(eventEntity)).willReturn(eventEntity);
                given(eventMapper.toResponseDto(eventEntity)).willReturn(updatedResponseDto);

                EventResponseDto result = eventService.updateEvent(eventId, updateDto);

                assertThat(result).isNotNull();
                assertThat(result.getName()).isEqualTo("Updated Rock Festival");
                assertThat(eventEntity.getName()).isEqualTo("Updated Rock Festival");
                assertThat(eventEntity.getVenueName()).isEqualTo("New Venue");
                verify(eventRepository).save(eventEntity);
        }

        @Test
        @DisplayName("updateEvent: Etkinlik bulunamazsa EVENT_NOT_FOUND fırlatılır")
        void updateEvent_WhenEventNotFound_ShouldThrowBaseException() {
                LocalDateTime start = LocalDateTime.now().plusDays(5);
                EventUpdateRequestDto updateDto = EventUpdateRequestDto.builder()
                                .name("Updated Event")
                                .date(start)
                                .endDate(start.plusHours(3))
                                .venueId(venueId)
                                .build();

                given(eventRepository.findById(eventId)).willReturn(Optional.empty());

                assertThatThrownBy(() -> eventService.updateEvent(eventId, updateDto))
                                .isInstanceOf(BaseException.class)
                                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                                                .isEqualTo(MessageType.EVENT_NOT_FOUND));

                verify(eventRepository, never()).save(any());
        }

        @Test
        @DisplayName("updateEvent: CANCELLED etkinlik güncellenemez → EVENT_ALREADY_CANCELLED")
        void updateEvent_WhenEventCancelled_ShouldThrowBaseException() {
                eventEntity.setStatus(EventStatus.CANCELLED);
                LocalDateTime start = LocalDateTime.now().plusDays(5);
                EventUpdateRequestDto updateDto = EventUpdateRequestDto.builder()
                                .name("Updated Event")
                                .date(start)
                                .endDate(start.plusHours(3))
                                .venueId(venueId)
                                .build();

                given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));

                assertThatThrownBy(() -> eventService.updateEvent(eventId, updateDto))
                                .isInstanceOf(BaseException.class)
                                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                                                .isEqualTo(MessageType.EVENT_ALREADY_CANCELLED));

                verify(eventRepository, never()).save(any());
        }

        @Test
        @DisplayName("updateEvent: Geçmiş tarih verilirse EVENT_DATE_IN_PAST fırlatılır")
        void updateEvent_WhenDateInPast_ShouldThrowBaseException() {
                LocalDateTime start = LocalDateTime.now().minusDays(1);
                EventUpdateRequestDto updateDto = EventUpdateRequestDto.builder()
                                .name("Updated Event")
                                .date(start)
                                .endDate(start.plusHours(3))
                                .venueId(venueId)
                                .build();

                given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));

                assertThatThrownBy(() -> eventService.updateEvent(eventId, updateDto))
                                .isInstanceOf(BaseException.class)
                                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                                                .isEqualTo(MessageType.EVENT_DATE_IN_PAST));

                verify(eventRepository, never()).save(any());
        }

        @Test
        @DisplayName("updateEvent: Belirtilen mekan veritabanında yoksa VENUE_NOT_FOUND fırlatılır")
        void updateEvent_WhenVenueNotFound_ShouldThrowBaseException() {
                UUID missingVenueId = UUID.randomUUID();
                LocalDateTime start = LocalDateTime.now().plusDays(5);
                EventUpdateRequestDto updateDto = EventUpdateRequestDto.builder()
                                .name("Updated Event")
                                .date(start)
                                .endDate(start.plusHours(3))
                                .venueId(missingVenueId)
                                .build();

                given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));
                given(venueRepository.findById(missingVenueId)).willReturn(Optional.empty());

                assertThatThrownBy(() -> eventService.updateEvent(eventId, updateDto))
                                .isInstanceOf(BaseException.class)
                                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                                                .isEqualTo(MessageType.VENUE_NOT_FOUND));

                verify(eventRepository, never()).save(any());
        }
}
