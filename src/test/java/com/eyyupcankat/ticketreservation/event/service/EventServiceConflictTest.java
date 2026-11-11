package com.eyyupcankat.ticketreservation.event.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.event.dto.EventCreateRequestDto;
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

import java.time.LocalDateTime;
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

@ExtendWith(MockitoExtension.class)
@DisplayName("EventService Scheduling Conflict Engine Unit Tests")
class EventServiceConflictTest {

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

    private UUID userId;
    private UUID venueId;
    private UUID eventId;
    private User organizer;
    private Venue venue;
    private LocalDateTime startDate;
    private LocalDateTime endDate;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        venueId = UUID.randomUUID();
        eventId = UUID.randomUUID();

        organizer = User.builder()
                .email("organizer@example.com")
                .role(Role.ORGANIZER)
                .build();
        organizer.setId(userId);

        venue = Venue.builder()
                .name("Zorlu PSM")
                .city("Istanbul")
                .address("Besiktas")
                .build();
        venue.setId(venueId);

        startDate = LocalDateTime.now().plusDays(10);
        endDate = startDate.plusHours(4);
    }

    @Test
    @DisplayName("createEvent: Mekanda çakışan etkinlik varsa 409 Conflict (VENUE_ALREADY_BOOKED) fırlatılır")
    void createEvent_WhenVenueHasConflict_ShouldThrowConflictException() {
        EventCreateRequestDto request = EventCreateRequestDto.builder()
                .userId(userId)
                .venueId(venueId)
                .name("Rock Festival")
                .date(startDate)
                .endDate(endDate)
                .build();

        given(userRepository.findById(userId)).willReturn(Optional.of(organizer));
        given(venueRepository.findById(venueId)).willReturn(Optional.of(venue));
        given(eventRepository.existsConflictingEvents(eq(venueId), eq(startDate), eq(endDate), isNull()))
                .willReturn(true);

        assertThatThrownBy(() -> eventService.createEvent(request))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.VENUE_ALREADY_BOOKED);

        verify(eventRepository, never()).save(any(Event.class));
    }

    @Test
    @DisplayName("createEvent: Mekanda çakışma yoksa etkinlik başarıyla oluşturulur")
    void createEvent_WhenNoConflict_ShouldCreateEventSuccessfully() {
        EventCreateRequestDto request = EventCreateRequestDto.builder()
                .userId(userId)
                .venueId(venueId)
                .name("Rock Festival")
                .date(startDate)
                .endDate(endDate)
                .build();

        Event event = Event.builder()
                .userId(userId)
                .venueId(venueId)
                .name(request.getName())
                .date(startDate)
                .endDate(endDate)
                .build();

        EventResponseDto responseDto = EventResponseDto.builder()
                .id(eventId)
                .name(request.getName())
                .date(startDate)
                .endDate(endDate)
                .build();

        given(userRepository.findById(userId)).willReturn(Optional.of(organizer));
        given(venueRepository.findById(venueId)).willReturn(Optional.of(venue));
        given(eventRepository.existsConflictingEvents(eq(venueId), eq(startDate), eq(endDate), isNull()))
                .willReturn(false);
        given(eventMapper.toEntity(request)).willReturn(event);
        given(eventRepository.save(event)).willReturn(event);
        given(eventMapper.toResponseDto(event)).willReturn(responseDto);

        EventResponseDto result = eventService.createEvent(request);

        assertThat(result).isNotNull();
        assertThat(result.getEndDate()).isEqualTo(endDate);
        verify(eventRepository).save(event);
    }

    @Test
    @DisplayName("updateEvent: Güncelleme esnasında mekanda başka çakışma varsa 409 Conflict fırlatılır")
    void updateEvent_WhenVenueHasConflict_ShouldThrowConflictException() {
        Event existingEvent = Event.builder()
                .userId(userId)
                .venueId(venueId)
                .name("Original Concert")
                .date(startDate)
                .endDate(endDate)
                .status(EventStatus.PUBLISHED)
                .build();
        existingEvent.setId(eventId);

        EventUpdateRequestDto request = EventUpdateRequestDto.builder()
                .name("Rescheduled Concert")
                .venueId(venueId)
                .date(startDate.plusDays(1))
                .endDate(endDate.plusDays(1))
                .build();

        given(eventRepository.findById(eventId)).willReturn(Optional.of(existingEvent));
        given(venueRepository.findById(venueId)).willReturn(Optional.of(venue));
        given(eventRepository.existsConflictingEvents(eq(venueId), eq(request.getDate()), eq(request.getEndDate()), eq(eventId)))
                .willReturn(true);

        assertThatThrownBy(() -> eventService.updateEvent(eventId, request))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.VENUE_ALREADY_BOOKED);

        verify(eventRepository, never()).save(any(Event.class));
    }

    @Test
    @DisplayName("updateEvent: Güncelleme esnasında çakışma yoksa etkinlik başarıyla güncellenir")
    void updateEvent_WhenNoConflict_ShouldUpdateSuccessfully() {
        Event existingEvent = Event.builder()
                .userId(userId)
                .venueId(venueId)
                .name("Original Concert")
                .date(startDate)
                .endDate(endDate)
                .status(EventStatus.PUBLISHED)
                .build();
        existingEvent.setId(eventId);

        EventUpdateRequestDto request = EventUpdateRequestDto.builder()
                .name("Updated Concert")
                .venueId(venueId)
                .date(startDate.plusDays(2))
                .endDate(endDate.plusDays(2))
                .build();

        EventResponseDto responseDto = EventResponseDto.builder()
                .id(eventId)
                .name(request.getName())
                .date(request.getDate())
                .endDate(request.getEndDate())
                .build();

        given(eventRepository.findById(eventId)).willReturn(Optional.of(existingEvent));
        given(venueRepository.findById(venueId)).willReturn(Optional.of(venue));
        given(eventRepository.existsConflictingEvents(eq(venueId), eq(request.getDate()), eq(request.getEndDate()), eq(eventId)))
                .willReturn(false);
        given(eventRepository.save(existingEvent)).willReturn(existingEvent);
        given(eventMapper.toResponseDto(existingEvent)).willReturn(responseDto);

        EventResponseDto result = eventService.updateEvent(eventId, request);

        assertThat(result).isNotNull();
        assertThat(existingEvent.getEndDate()).isEqualTo(request.getEndDate());
        verify(eventRepository).save(existingEvent);
    }
}

