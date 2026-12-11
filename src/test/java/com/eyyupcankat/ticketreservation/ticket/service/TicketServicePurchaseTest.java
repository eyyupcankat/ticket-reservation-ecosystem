package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeResult;
import com.eyyupcankat.ticketreservation.pricing.service.PricingService;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.ticket.mapper.TicketMapper;
import com.eyyupcankat.ticketreservation.ticket.repository.OutboxEventRepository;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.eyyupcankat.ticketreservation.ticket.service.TicketPurchaseTransactionDelegate.PendingPurchaseContext;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * {@link TicketPurchaseTransactionDelegate} için katı rezervasyon modeli,
 * güvenlik el sıkışması (IDOR + sahiplik + organizatör KYC) ve tembel süre aşımı birim testleri.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("TicketServicePurchase (Handshake & Strict Hold) Unit Tests")
class TicketServicePurchaseTest {

    @Mock
    private TicketRepository ticketRepository;

    @Mock
    private SeatRepository seatRepository;

    @Mock
    private EventRepository eventRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private PricingService pricingService;

    @Mock
    private TicketMapper ticketMapper;

    private TicketPurchaseTransactionDelegate purchaseDelegate;

    private UUID userId;
    private UUID organizerId;
    private UUID otherUserId;
    private UUID seatId;
    private UUID eventId;
    private UUID ticketId;

    private User userEntity;
    private User organizerEntity;
    private Seat lockedSeat;
    private Event publishedEvent;
    private Ticket pendingTicket;
    private TicketResponseDto responseDto;
    private TicketPurchaseRequestDto requestDto;

    @BeforeEach
    void setUp() {
        purchaseDelegate = new TicketPurchaseTransactionDelegate(
                ticketRepository,
                seatRepository,
                eventRepository,
                userRepository,
                outboxEventRepository,
                pricingService,
                ticketMapper,
                new ObjectMapper().findAndRegisterModules()
        );

        userId = UUID.randomUUID();
        organizerId = UUID.randomUUID();
        otherUserId = UUID.randomUUID();
        seatId = UUID.randomUUID();
        eventId = UUID.randomUUID();
        ticketId = UUID.randomUUID();

        userEntity = User.builder()
                .email("buyer@example.com")
                .role(Role.USER)
                .build();
        userEntity.setId(userId);

        organizerEntity = User.builder()
                .email("organizer@example.com")
                .role(Role.ORGANIZER)
                .subMerchantKey("sub-merchant-key-vip")
                .build();
        organizerEntity.setId(organizerId);

        lockedSeat = Seat.builder()
                .eventId(eventId)
                .seatCode("VIP-01")
                .price(BigDecimal.valueOf(750.00))
                .status(SeatStatus.LOCKED)
                .lockedBy(userId)
                .lockExpiresAt(Instant.now().plusSeconds(600))
                .version(1L)
                .build();
        lockedSeat.setId(seatId);
        lockedSeat.initSeatState();

        publishedEvent = Event.builder()
                .userId(organizerId)
                .name("Jazz Night")
                .venueName("Zorlu PSM")
                .venueAddress("Istanbul")
                .date(LocalDateTime.now().plusDays(10))
                .status(EventStatus.PUBLISHED)
                .build();
        publishedEvent.setId(eventId);

        pendingTicket = Ticket.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .purchasePrice(new BigDecimal("750.00"))
                .platformCommission(new BigDecimal("75.00"))
                .organizerNetAmount(new BigDecimal("675.00"))
                .qrCodeHash(null)
                .status(TicketStatus.PENDING)
                .build();
        pendingTicket.setId(ticketId);

        responseDto = TicketResponseDto.builder()
                .id(ticketId)
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .purchasePrice(new BigDecimal("750.00"))
                .status(TicketStatus.COMPLETED)
                .seatCode("VIP-01")
                .eventName("Jazz Night")
                .build();

        requestDto = TicketPurchaseRequestDto.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .cardToken("tok_test_card_123")
                .currency("TRY")
                .build();
    }

    @Test
    @DisplayName("Başarılı el sıkışması: Faz 1 PENDING bilet açar, Faz 3a LOCKED koltuğu SOLD yapar ve bileti COMPLETED olarak keser")
    void executePurchase_WhenValidLockedSeat_ShouldSellSeatAndCreateTicket() {
        // GIVEN
        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(userRepository.findById(organizerId)).willReturn(Optional.of(organizerEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(publishedEvent));
        given(pricingService.calculateDynamicSeatPrice(seatId)).willReturn(new BigDecimal("750.00"));
        given(ticketRepository.saveAndFlush(any(Ticket.class))).willReturn(pendingTicket);
        given(ticketRepository.findById(ticketId)).willReturn(Optional.of(pendingTicket));
        given(ticketRepository.save(any(Ticket.class))).willAnswer(inv -> inv.getArgument(0));
        given(seatRepository.save(any(Seat.class))).willAnswer(inv -> inv.getArgument(0));
        given(ticketMapper.toDetailedResponseDto(
                any(Ticket.class), anyString(), any(LocalDateTime.class), anyString(), anyString()
        )).willReturn(responseDto);

        // WHEN: Faz 1 (Prepare) + Faz 3a (Finalize)
        PendingPurchaseContext ctx = purchaseDelegate.preparePendingTicket(requestDto, userId, false);
        PaymentChargeResult chargeResult = new PaymentChargeResult(
                "trans-123", "item-456", new BigDecimal("750.00"), "TRY", Instant.now());
        TicketResponseDto result = purchaseDelegate.finalizeCompletedTicket(ctx, chargeResult);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getStatus()).isEqualTo(TicketStatus.COMPLETED);
        assertThat(lockedSeat.getStatus()).isEqualTo(SeatStatus.SOLD);
        assertThat(lockedSeat.getLockedBy()).isNull();
        assertThat(lockedSeat.getLockExpiresAt()).isNull();

        ArgumentCaptor<Ticket> ticketCaptor = ArgumentCaptor.forClass(Ticket.class);
        verify(ticketRepository).saveAndFlush(ticketCaptor.capture());
        assertThat(ticketCaptor.getValue().getPurchasePrice()).isEqualByComparingTo(new BigDecimal("750.00"));
        assertThat(ticketCaptor.getValue().getStatus()).isEqualTo(TicketStatus.PENDING);
        verify(seatRepository).save(lockedSeat);
        verify(outboxEventRepository).save(any(OutboxEvent.class));
    }

    @Test
    @DisplayName("Katı Rezervasyon Kuralı: AVAILABLE koltuğa doğrudan satın alma denemesi SEAT_NOT_LOCKED_FOR_PURCHASE (400) fırlatır")
    void executePurchase_WhenSeatIsAvailable_ShouldThrowNotLockedException() {
        // GIVEN
        lockedSeat.setStatus(SeatStatus.AVAILABLE);
        lockedSeat.setLockedBy(null);
        lockedSeat.setLockExpiresAt(null);
        lockedSeat.initSeatState();

        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(userRepository.findById(organizerId)).willReturn(Optional.of(organizerEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(publishedEvent));

        // WHEN + THEN
        assertThatThrownBy(() -> purchaseDelegate.preparePendingTicket(requestDto, userId, false))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_NOT_LOCKED_FOR_PURCHASE));

        verify(ticketRepository, never()).saveAndFlush(any());
        verify(seatRepository, never()).save(any());
    }

    @Test
    @DisplayName("Süresi dolmuş kilit (isLockExpired): SEAT_LOCK_EXPIRED (409) fırlatır")
    void executePurchase_WhenLockExpired_ShouldThrowLockExpiredException() {
        // GIVEN
        lockedSeat.setLockExpiresAt(Instant.now().minusSeconds(5));

        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(userRepository.findById(organizerId)).willReturn(Optional.of(organizerEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(publishedEvent));

        // WHEN + THEN
        assertThatThrownBy(() -> purchaseDelegate.preparePendingTicket(requestDto, userId, false))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_LOCK_EXPIRED));

        verify(ticketRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Başkasının kilitlediği koltukta SEAT_ALREADY_LOCKED_BY_OTHER (409) fırlatır")
    void executePurchase_WhenLockedByAnotherUser_ShouldThrowConflictException() {
        // GIVEN
        lockedSeat.setLockedBy(otherUserId);

        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(userRepository.findById(organizerId)).willReturn(Optional.of(organizerEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(publishedEvent));

        // WHEN + THEN
        assertThatThrownBy(() -> purchaseDelegate.preparePendingTicket(requestDto, userId, false))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_ALREADY_LOCKED_BY_OTHER));

        verify(ticketRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("IDOR Koruması: Farklı JWT kullanıcısı başkası adına bilet kesemez -> ACCESS_DENIED (403)")
    void executePurchase_WhenAuthenticatedUserDiffersFromRequestUser_ShouldThrowAccessDenied() {
        // WHEN + THEN
        assertThatThrownBy(() -> purchaseDelegate.preparePendingTicket(requestDto, otherUserId, false))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.ACCESS_DENIED));

        verify(userRepository, never()).findById(any());
        verify(ticketRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("SOLD koltukta SEAT_ALREADY_RESERVED (409) fırlatır")
    void executePurchase_WhenSeatAlreadySold_ShouldThrowSeatAlreadyReserved() {
        // GIVEN
        lockedSeat.setStatus(SeatStatus.SOLD);
        lockedSeat.setLockedBy(null);
        lockedSeat.setLockExpiresAt(null);
        lockedSeat.initSeatState();

        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(userRepository.findById(organizerId)).willReturn(Optional.of(organizerEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(publishedEvent));

        // WHEN + THEN
        assertThatThrownBy(() -> purchaseDelegate.preparePendingTicket(requestDto, userId, false))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_ALREADY_RESERVED));

        verify(ticketRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Cross-Event Koruması: Koltuk başka bir etkinliğe aitse SEAT_NOT_FOUND (404) fırlatır")
    void executePurchase_WhenSeatBelongsToDifferentEvent_ShouldThrowSeatNotFound() {
        // GIVEN
        lockedSeat.setEventId(UUID.randomUUID());

        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(publishedEvent));

        // WHEN + THEN
        assertThatThrownBy(() -> purchaseDelegate.preparePendingTicket(requestDto, userId, false))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_NOT_FOUND));

        verify(ticketRepository, never()).saveAndFlush(any());
    }
}
