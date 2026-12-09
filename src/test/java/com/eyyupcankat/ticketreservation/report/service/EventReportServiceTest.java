package com.eyyupcankat.ticketreservation.report.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.event.service.EventService;
import com.eyyupcankat.ticketreservation.report.dto.EventReportCreateRequestDto;
import com.eyyupcankat.ticketreservation.report.dto.EventReportResponseDto;
import com.eyyupcankat.ticketreservation.report.entity.EventReport;
import com.eyyupcankat.ticketreservation.report.enums.ReportReason;
import com.eyyupcankat.ticketreservation.report.enums.ReportStatus;
import com.eyyupcankat.ticketreservation.report.mapper.EventReportMapper;
import com.eyyupcankat.ticketreservation.report.repository.EventReportRepository;
import com.eyyupcankat.ticketreservation.report.service.impl.EventReportServiceImpl;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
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
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * EventReportService Birim Testleri.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("EventReportService Unit Tests")
class EventReportServiceTest {

    @Mock
    private EventReportRepository eventReportRepository;

    @Mock
    private EventRepository eventRepository;

    @Mock
    private EventService eventService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private TicketRepository ticketRepository;

    @Mock
    private SecurityService securityService;

    @Mock
    private EventReportMapper eventReportMapper;

    @InjectMocks
    private EventReportServiceImpl eventReportService;

    private UUID eventId;
    private UUID userId;
    private String userEmail;
    private User user;
    private Event event;
    private EventReportCreateRequestDto createDto;
    private EventReport reportEntity;
    private EventReportResponseDto responseDto;

    @BeforeEach
    void setUp() {
        eventId = UUID.randomUUID();
        userId = UUID.randomUUID();
        userEmail = "reporter@example.com";

        user = User.builder()
                .email(userEmail)
                .role(Role.USER)
                .isVerified(true)
                .build();
        user.setId(userId);

        LocalDateTime now = LocalDateTime.now().plusDays(10);
        event = Event.builder()
                .userId(UUID.randomUUID())
                .name("Rock Festival")
                .date(now)
                .endDate(now.plusHours(4))
                .status(EventStatus.PUBLISHED)
                .build();
        event.setId(eventId);

        createDto = EventReportCreateRequestDto.builder()
                .reason(ReportReason.ORGANIZER_FRAUD)
                .description("Organizer is suspected of fraud.")
                .build();

        reportEntity = EventReport.builder()
                .eventId(eventId)
                .reporterId(userId)
                .reason(ReportReason.ORGANIZER_FRAUD)
                .description("Organizer is suspected of fraud.")
                .status(ReportStatus.PENDING)
                .isVerifiedBuyer(true)
                .build();
        reportEntity.setId(UUID.randomUUID());

        responseDto = EventReportResponseDto.builder()
                .id(reportEntity.getId())
                .eventId(eventId)
                .reporterId(userId)
                .reason(ReportReason.ORGANIZER_FRAUD)
                .description(reportEntity.getDescription())
                .status(ReportStatus.PENDING)
                .isVerifiedBuyer(true)
                .build();
    }

    @Test
    @DisplayName("reportEvent: Şikayet başarıyla oluşturulur ve eşik aşılmadığı için etkinlik PUBLISHED kalır")
    void reportEvent_WhenBelowThreshold_ShouldCreateReportWithoutSuspendingEvent() {
        // GIVEN
        given(userRepository.findByEmailIgnoreCase(userEmail)).willReturn(Optional.of(user));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(event));
        given(eventReportRepository.existsByEventIdAndReporterId(eventId, userId)).willReturn(false);
        given(ticketRepository.existsByUserIdAndEventId(userId, eventId)).willReturn(true);
        given(eventReportMapper.toEntity(createDto)).willReturn(reportEntity);
        given(eventReportRepository.save(any(EventReport.class))).willReturn(reportEntity);
        given(eventReportRepository.countByEventIdAndStatusAndIsVerifiedBuyer(eventId, ReportStatus.PENDING, true)).willReturn(3L);
        given(eventReportMapper.toResponseDto(reportEntity)).willReturn(responseDto);

        // WHEN
        EventReportResponseDto result = eventReportService.reportEvent(eventId, createDto, userEmail);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getStatus()).isEqualTo(ReportStatus.PENDING);
        assertThat(result.isVerifiedBuyer()).isTrue();
        assertThat(event.getStatus()).isEqualTo(EventStatus.PUBLISHED);
        verify(eventReportRepository).save(any(EventReport.class));
        verify(eventService, never()).suspendEventForFraud(any(), any());
        verify(eventRepository, never()).save(any(Event.class));
    }

    @Test
    @DisplayName("reportEvent: Mükerrer şikayette bulunulamaz → EVENT_ALREADY_REPORTED (409 Conflict)")
    void reportEvent_WhenAlreadyReported_ShouldThrowConflictException() {
        // GIVEN
        given(userRepository.findByEmailIgnoreCase(userEmail)).willReturn(Optional.of(user));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(event));
        given(eventReportRepository.existsByEventIdAndReporterId(eventId, userId)).willReturn(true);

        // WHEN & THEN
        assertThatThrownBy(() -> eventReportService.reportEvent(eventId, createDto, userEmail))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.EVENT_ALREADY_REPORTED));

        verify(eventReportRepository, never()).save(any(EventReport.class));
    }

    @Test
    @DisplayName("reportEvent: 5. doğrulanmış biletli şikayet kaydedildiğinde etkinlik otomatik SUSPENDED yapılır")
    void reportEvent_WhenVerifiedBuyerThresholdReached_ShouldAutoSuspendEvent() {
        // GIVEN
        given(userRepository.findByEmailIgnoreCase(userEmail)).willReturn(Optional.of(user));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(event));
        given(eventReportRepository.existsByEventIdAndReporterId(eventId, userId)).willReturn(false);
        given(ticketRepository.existsByUserIdAndEventId(userId, eventId)).willReturn(true);
        given(eventReportMapper.toEntity(createDto)).willReturn(reportEntity);
        given(eventReportRepository.save(any(EventReport.class))).willReturn(reportEntity);
        given(eventReportRepository.countByEventIdAndStatusAndIsVerifiedBuyer(eventId, ReportStatus.PENDING, true)).willReturn(5L);
        given(eventReportMapper.toResponseDto(reportEntity)).willReturn(responseDto);

        // WHEN
        EventReportResponseDto result = eventReportService.reportEvent(eventId, createDto, userEmail);

        // THEN
        assertThat(result).isNotNull();
        verify(eventService).suspendEventForFraud(eq(eventId), contains("5 adet doğrulanmış biletli müşteri şikayeti"));
        verify(eventRepository, never()).save(any(Event.class));
    }

    @Test
    @DisplayName("reportEvent: Bilet almamış dış kullanıcı şikayet ettiğinde eşik aşılsa dahi etkinlik SUSPENDED OLMAZ (Anti-Sabotaj)")
    void reportEvent_WhenNotVerifiedBuyerEvenIfReportsExist_ShouldNotAutoSuspendEvent() {
        // GIVEN: Bilet almamış kullanıcı
        reportEntity.setVerifiedBuyer(false);
        responseDto.setVerifiedBuyer(false);

        given(userRepository.findByEmailIgnoreCase(userEmail)).willReturn(Optional.of(user));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(event));
        given(eventReportRepository.existsByEventIdAndReporterId(eventId, userId)).willReturn(false);
        given(ticketRepository.existsByUserIdAndEventId(userId, eventId)).willReturn(false);
        given(eventReportMapper.toEntity(createDto)).willReturn(reportEntity);
        given(eventReportRepository.save(any(EventReport.class))).willReturn(reportEntity);
        // Doğrulanmış müşteri sayısı 0
        given(eventReportRepository.countByEventIdAndStatusAndIsVerifiedBuyer(eventId, ReportStatus.PENDING, true)).willReturn(0L);
        given(eventReportMapper.toResponseDto(reportEntity)).willReturn(responseDto);

        // WHEN
        EventReportResponseDto result = eventReportService.reportEvent(eventId, createDto, userEmail);

        // THEN: Rapor kaydedilir fakat etkinlik PUBLISHED kalır!
        assertThat(result).isNotNull();
        assertThat(result.isVerifiedBuyer()).isFalse();
        assertThat(event.getStatus()).isEqualTo(EventStatus.PUBLISHED);
        verify(eventService, never()).suspendEventForFraud(any(), any());
        verify(eventRepository, never()).save(any(Event.class));
    }

    @Test
    @DisplayName("reportEvent: Kullanıcı bulunamazsa USER_NOT_FOUND fırlatılır")
    void reportEvent_WhenUserNotFound_ShouldThrowException() {
        // GIVEN
        given(userRepository.findByEmailIgnoreCase(userEmail)).willReturn(Optional.empty());

        // WHEN & THEN
        assertThatThrownBy(() -> eventReportService.reportEvent(eventId, createDto, userEmail))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.USER_NOT_FOUND));

        verify(eventReportRepository, never()).save(any(EventReport.class));
    }

    @Test
    @DisplayName("reportEvent: Etkinlik bulunamazsa EVENT_NOT_FOUND fırlatılır")
    void reportEvent_WhenEventNotFound_ShouldThrowException() {
        // GIVEN
        given(userRepository.findByEmailIgnoreCase(userEmail)).willReturn(Optional.of(user));
        given(eventRepository.findById(eventId)).willReturn(Optional.empty());

        // WHEN & THEN
        assertThatThrownBy(() -> eventReportService.reportEvent(eventId, createDto, userEmail))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.EVENT_NOT_FOUND));

        verify(eventReportRepository, never()).save(any(EventReport.class));
    }

    @Test
    @DisplayName("getReportsByEventId: Admin sorguladığında reporterId korunarak döner")
    void getReportsByEventId_WhenAdmin_ShouldPreserveReporterId() {
        // GIVEN
        Pageable pageable = PageRequest.of(0, 10);
        User adminUser = User.builder().email("admin@test.com").role(Role.ADMIN).build();
        given(eventRepository.existsById(eventId)).willReturn(true);
        given(securityService.getAuthenticatedUser()).willReturn(adminUser);
        given(eventReportRepository.findByEventId(eventId, pageable))
                .willReturn(new PageImpl<>(List.of(reportEntity), pageable, 1));
        given(eventReportMapper.toResponseDto(reportEntity)).willReturn(responseDto);

        // WHEN
        Page<EventReportResponseDto> result = eventReportService.getReportsByEventId(eventId, pageable);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().get(0).getReporterId()).isEqualTo(userId);
    }

    @Test
    @DisplayName("getReportsByEventId: Organizatör sorguladığında reporterId maskelenir (KVKK & Anti-Misilleme)")
    void getReportsByEventId_WhenOrganizer_ShouldMaskReporterId() {
        // GIVEN
        Pageable pageable = PageRequest.of(0, 10);
        User organizerUser = User.builder().email("organizer@test.com").role(Role.ORGANIZER).build();
        given(eventRepository.existsById(eventId)).willReturn(true);
        given(securityService.getAuthenticatedUser()).willReturn(organizerUser);
        given(eventReportRepository.findByEventId(eventId, pageable))
                .willReturn(new PageImpl<>(List.of(reportEntity), pageable, 1));
        given(eventReportMapper.toResponseDto(reportEntity)).willReturn(responseDto);

        // WHEN
        Page<EventReportResponseDto> result = eventReportService.getReportsByEventId(eventId, pageable);

        // THEN: reporterId null maskeli olmalıdır
        assertThat(result).isNotNull();
        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().get(0).getReporterId()).isNull();
    }

    @Test
    @DisplayName("getReportsByEventId: Olmayan etkinlik için EVENT_NOT_FOUND fırlatılır")
    void getReportsByEventId_WhenEventNotFound_ShouldThrowException() {
        // GIVEN
        Pageable pageable = PageRequest.of(0, 10);
        given(eventRepository.existsById(eventId)).willReturn(false);

        // WHEN & THEN
        assertThatThrownBy(() -> eventReportService.getReportsByEventId(eventId, pageable))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.EVENT_NOT_FOUND));
    }
}
