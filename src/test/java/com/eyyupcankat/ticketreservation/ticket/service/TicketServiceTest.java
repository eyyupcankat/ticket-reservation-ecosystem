package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.payment.enums.PayoutStatus;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketFilterRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.ticket.mapper.TicketMapper;
import com.eyyupcankat.ticketreservation.ticket.repository.OutboxEventRepository;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.LocalDateTime;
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
 * TicketServiceImpl için JUnit 5 + Mockito Unit Testleri.
 *
 * <p>Kritik Test Senaryoları:
 * - Aynı koltuğa çift satın alma denemesi (LOCKED/SOLD statüsü)
 * - Kullanıcı/Koltuk/Etkinlik yokken satın alma
 * - Fiyatın client'tan değil seat entity'den alındığı doğrulama
 * - İade sadece COMPLETED biletle yapılabilir
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("TicketService Unit Tests")
class TicketServiceTest {

    @Mock
    private TicketRepository ticketRepository;

    @Mock
    private EventRepository eventRepository;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private TicketMapper ticketMapper;

    @Mock
    private SecurityService securityService;

    @Mock
    private OrderSagaOrchestrator orderSagaOrchestrator;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @InjectMocks
    private TicketServiceImpl ticketService;

    private UUID ticketId;
    private UUID userId;
    private UUID seatId;
    private UUID eventId;

    private User userEntity;
    private Event eventEntity;
    private Ticket ticketEntity;
    private TicketResponseDto ticketResponseDto;
    private TicketPurchaseRequestDto purchaseRequestDto;

    @BeforeEach
    void setUp() {
        ticketId = UUID.randomUUID();
        userId = UUID.randomUUID();
        seatId = UUID.randomUUID();
        eventId = UUID.randomUUID();

        userEntity = User.builder()
                .email("buyer@example.com")
                .role(Role.USER)
                .build();
        userEntity.setId(userId);

        eventEntity = Event.builder()
                .userId(UUID.randomUUID())
                .name("Summer Festival")
                .venueName("Harbiye")
                .venueAddress("Istanbul")
                .date(LocalDateTime.now().plusDays(5))
                .status(EventStatus.PUBLISHED)
                .build();
        eventEntity.setId(eventId);

        ticketEntity = Ticket.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .purchasePrice(BigDecimal.valueOf(500.00))
                .qrCodeHash(UUID.randomUUID().toString())
                .paymentTransId("pay-trans-500")
                .paymentItemTransId("pay-item-500")
                .status(TicketStatus.COMPLETED)
                .payoutStatus(PayoutStatus.HELD)
                .build();
        ticketEntity.setId(ticketId);
        ticketEntity.setCreatedAt(LocalDateTime.now());
        ticketEntity.setUpdatedAt(LocalDateTime.now());

        ticketResponseDto = TicketResponseDto.builder()
                .id(ticketId)
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .purchasePrice(BigDecimal.valueOf(500.00))
                .status(TicketStatus.COMPLETED)
                .eventName("Summer Festival")
                .venueName("Harbiye")
                .seatCode("VIP-01")
                .build();

        purchaseRequestDto = TicketPurchaseRequestDto.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .cardToken("tok_test_card_123")
                .currency("TRY")
                .build();
    }

    // ─── purchaseTicket (OrderSagaOrchestrator Delegation) ────────────────────────

    @Test
    @DisplayName("purchaseTicket: 3 fazlı Saga orkestratörüne (OrderSagaOrchestrator) delege eder ve sonucu döner")
    void purchaseTicket_ShouldDelegateToOrderSagaOrchestrator() {
        // GIVEN
        given(orderSagaOrchestrator.purchaseTicket(purchaseRequestDto)).willReturn(ticketResponseDto);

        // WHEN
        TicketResponseDto result = ticketService.purchaseTicket(purchaseRequestDto);

        // THEN
        assertThat(result).isSameAs(ticketResponseDto);
        assertThat(result.getStatus()).isEqualTo(TicketStatus.COMPLETED);
        verify(orderSagaOrchestrator).purchaseTicket(purchaseRequestDto);
    }

    @Test
    @DisplayName("purchaseTicket: Saga orkestratörü hata fırlattığında fail-secure olarak istisnayı aynen yukarı iletir")
    void purchaseTicket_WhenOrchestratorThrows_ShouldPropagateException() {
        // GIVEN
        given(orderSagaOrchestrator.purchaseTicket(purchaseRequestDto))
                .willThrow(new BaseException(MessageType.SEAT_NOT_LOCKED_FOR_PURCHASE, "VIP-01", "AVAILABLE"));

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.purchaseTicket(purchaseRequestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_NOT_LOCKED_FOR_PURCHASE));

        verify(orderSagaOrchestrator).purchaseTicket(purchaseRequestDto);
    }

    // ─── getTicketById ────────────────────────────────────────────────────────────

    @Test
    @DisplayName("getTicketById: Mevcut ID ile bilet başarıyla getirilir")
    void getTicketById_WhenTicketExists_ShouldReturnDto() {
        // GIVEN
        given(ticketRepository.findById(ticketId)).willReturn(Optional.of(ticketEntity));
        given(ticketMapper.toResponseDto(ticketEntity)).willReturn(ticketResponseDto);

        // WHEN
        TicketResponseDto result = ticketService.getTicketById(ticketId);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo(ticketId);
    }

    @Test
    @DisplayName("getTicketById: Olmayan ID ile TICKET_NOT_FOUND fırlatılır")
    void getTicketById_WhenTicketNotFound_ShouldThrowBaseException() {
        // GIVEN
        given(ticketRepository.findById(ticketId)).willReturn(Optional.empty());

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.getTicketById(ticketId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.TICKET_NOT_FOUND));
    }

    // ─── initiateRefund ───────────────────────────────────────────────────────────

    @Test
    @DisplayName("initiateRefund: COMPLETED + HELD bilet ve gelecekteki PUBLISHED etkinlik için REFUND_PENDING ve OutboxEvent kaydedilir")
    void initiateRefund_WhenTicketIsCompleted_ShouldSetRefundPendingAndSaveOutbox() {
        // GIVEN
        ticketEntity.setStatus(TicketStatus.COMPLETED);
        ticketEntity.setPayoutStatus(PayoutStatus.HELD);
        given(ticketRepository.findById(ticketId)).willReturn(Optional.of(ticketEntity));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));
        given(ticketMapper.toResponseDto(ticketEntity)).willReturn(
                TicketResponseDto.builder().id(ticketId).status(TicketStatus.REFUND_PENDING).build()
        );

        // WHEN
        TicketResponseDto result = ticketService.initiateRefund(ticketId);

        // THEN
        assertThat(result.getStatus()).isEqualTo(TicketStatus.REFUND_PENDING);
        assertThat(ticketEntity.getStatus()).isEqualTo(TicketStatus.REFUND_PENDING);
        verify(ticketRepository).save(ticketEntity);

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertThat(outboxCaptor.getValue().getEventType()).isEqualTo(OutboxEventType.TICKET_REFUND_REQUESTED);
        assertThat(outboxCaptor.getValue().getAggregateId()).isEqualTo(ticketId);
    }

    @Test
    @DisplayName("initiateRefund: PENDING bilet için legacy iptal yerine TICKET_NOT_ELIGIBLE_FOR_REFUND (409) fırlatılır")
    void initiateRefund_WhenTicketIsPending_ShouldThrowTicketNotEligibleForRefund() {
        // GIVEN: PENDING biletler Stage 6.5a Saga & StalePendingTicketScheduler tarafından yönetilir
        ticketEntity.setStatus(TicketStatus.PENDING);
        given(ticketRepository.findById(ticketId)).willReturn(Optional.of(ticketEntity));

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.initiateRefund(ticketId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.TICKET_NOT_ELIGIBLE_FOR_REFUND));

        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("initiateRefund: COMPLETED olmayan (REFUNDED) bilet için TICKET_NOT_ELIGIBLE_FOR_REFUND fırlatılır")
    void initiateRefund_WhenTicketIsAlreadyRefunded_ShouldThrowBaseException() {
        // GIVEN: Bilet zaten REFUNDED durumunda
        ticketEntity.setStatus(TicketStatus.REFUNDED);
        given(ticketRepository.findById(ticketId)).willReturn(Optional.of(ticketEntity));

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.initiateRefund(ticketId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.TICKET_NOT_ELIGIBLE_FOR_REFUND));

        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("initiateRefund: Olmayan bilet ID ile TICKET_NOT_FOUND fırlatılır")
    void initiateRefund_WhenTicketNotFound_ShouldThrowBaseException() {
        // GIVEN
        given(ticketRepository.findById(ticketId)).willReturn(Optional.empty());

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.initiateRefund(ticketId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.TICKET_NOT_FOUND));
    }

    // ─── searchTickets ────────────────────────────────────────────────────────────

    @Test
    @DisplayName("searchTickets: Başkasının biletleri sorgulandığında ACCESS_DENIED fırlatır")
    void searchTickets_WhenNotAccountOwner_ShouldThrowAccessDenied() {
        PageRequest pageable = PageRequest.of(0, 10);
        User currentUser = User.builder().email("user@example.com").role(Role.USER).build();
        currentUser.setId(UUID.randomUUID());

        TicketFilterRequestDto filter = TicketFilterRequestDto.builder()
                .userId(userId)
                .build();

        given(securityService.getAuthenticatedUser()).willReturn(currentUser);
        given(securityService.isAccountOwner(userId)).willReturn(false);

        assertThatThrownBy(() -> ticketService.searchTickets(filter, pageable))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType()).isEqualTo(MessageType.ACCESS_DENIED));
    }

    @Test
    @DisplayName("searchTickets: Etkinlik filtresinde kullanıcı admin/organizer değilse otomatik olarak kendi ID'sine sınırlandırılır")
    void searchTickets_WhenEventFilterAndNotOrganizerOrAdmin_ShouldScopeToCurrentUser() {
        PageRequest pageable = PageRequest.of(0, 10);
        User currentUser = User.builder().email("user@example.com").role(Role.USER).build();
        currentUser.setId(userId);

        TicketFilterRequestDto filter = TicketFilterRequestDto.builder()
                .eventId(eventId)
                .build();

        given(securityService.getAuthenticatedUser()).willReturn(currentUser);
        given(securityService.isEventOrganizer(eventId)).willReturn(false);

        Page<Ticket> ticketPage = new PageImpl<>(List.of(ticketEntity), pageable, 1);
        given(ticketRepository.findAll(any(Specification.class), eq(pageable))).willReturn(ticketPage);
        given(ticketMapper.toResponseDto(ticketEntity)).willReturn(ticketResponseDto);

        Page<TicketResponseDto> result = ticketService.searchTickets(filter, pageable);

        assertThat(result.getTotalElements()).isEqualTo(1);
        // filter.userId currentUser.getId() olarak set edilmiş olmalı
        assertThat(filter.getUserId()).isEqualTo(userId);
    }

    @Test
    @DisplayName("searchTickets: Etkinlik filtresinde kullanıcı organizatör ise tüm katılımcı biletlerini görebilir")
    void searchTickets_WhenEventFilterAndOrganizer_ShouldAllowFullEventSearch() {
        PageRequest pageable = PageRequest.of(0, 10);
        User organizer = User.builder().email("org@example.com").role(Role.ORGANIZER).build();
        organizer.setId(UUID.randomUUID());

        TicketFilterRequestDto filter = TicketFilterRequestDto.builder()
                .eventId(eventId)
                .build();

        given(securityService.getAuthenticatedUser()).willReturn(organizer);
        given(securityService.isEventOrganizer(eventId)).willReturn(true);

        Page<Ticket> ticketPage = new PageImpl<>(List.of(ticketEntity), pageable, 1);
        given(ticketRepository.findAll(any(Specification.class), eq(pageable))).willReturn(ticketPage);
        given(ticketMapper.toResponseDto(ticketEntity)).willReturn(ticketResponseDto);

        Page<TicketResponseDto> result = ticketService.searchTickets(filter, pageable);

        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(filter.getUserId()).isNull(); // filter.userId kısıtlanmadı
    }

    @Test
    @DisplayName("searchTickets: Parametresiz çağrıda normal kullanıcı yalnızca kendi biletlerini görür")
    void searchTickets_WhenNoFilterAndNormalUser_ShouldScopeToCurrentUser() {
        PageRequest pageable = PageRequest.of(0, 10);
        User currentUser = User.builder().email("user@example.com").role(Role.USER).build();
        currentUser.setId(userId);

        TicketFilterRequestDto filter = new TicketFilterRequestDto();

        given(securityService.getAuthenticatedUser()).willReturn(currentUser);
        Page<Ticket> ticketPage = new PageImpl<>(List.of(ticketEntity), pageable, 1);
        given(ticketRepository.findAll(any(Specification.class), eq(pageable))).willReturn(ticketPage);
        given(ticketMapper.toResponseDto(ticketEntity)).willReturn(ticketResponseDto);

        Page<TicketResponseDto> result = ticketService.searchTickets(filter, pageable);

        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(filter.getUserId()).isEqualTo(userId);
    }

    @Test
    @DisplayName("searchTickets: Parametresiz çağrıda Admin tüm biletleri filtresiz görür")
    void searchTickets_WhenNoFilterAndAdmin_ShouldReturnAllTickets() {
        PageRequest pageable = PageRequest.of(0, 10);
        User adminUser = User.builder().email("admin@example.com").role(Role.ADMIN).build();
        adminUser.setId(UUID.randomUUID());

        TicketFilterRequestDto filter = new TicketFilterRequestDto();

        given(securityService.getAuthenticatedUser()).willReturn(adminUser);
        Page<Ticket> ticketPage = new PageImpl<>(List.of(ticketEntity), pageable, 1);
        given(ticketRepository.findAll(any(Specification.class), eq(pageable))).willReturn(ticketPage);
        given(ticketMapper.toResponseDto(ticketEntity)).willReturn(ticketResponseDto);

        Page<TicketResponseDto> result = ticketService.searchTickets(filter, pageable);

        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(filter.getUserId()).isNull();
    }
}

