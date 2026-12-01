package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.ticket.mapper.TicketMapper;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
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
 * güvenlik el sıkışması (IDOR + sahiplik) ve tembel süre aşımı birim testleri.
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
    private TicketMapper ticketMapper;

    @InjectMocks
    private TicketPurchaseTransactionDelegate purchaseDelegate;

    private UUID userId;
    private UUID otherUserId;
    private UUID seatId;
    private UUID eventId;
    private UUID ticketId;

    private User userEntity;
    private Seat lockedSeat;
    private Event publishedEvent;
    private Ticket savedTicket;
    private TicketResponseDto responseDto;
    private TicketPurchaseRequestDto requestDto;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        otherUserId = UUID.randomUUID();
        seatId = UUID.randomUUID();
        eventId = UUID.randomUUID();
        ticketId = UUID.randomUUID();

        userEntity = User.builder()
                .email("buyer@example.com")
                .role(Role.USER)
                .build();
        userEntity.setId(userId);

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
                .userId(UUID.randomUUID())
                .name("Jazz Night")
                .venueName("Zorlu PSM")
                .venueAddress("Istanbul")
                .date(LocalDateTime.now().plusDays(10))
                .status(EventStatus.PUBLISHED)
                .build();
        publishedEvent.setId(eventId);

        savedTicket = Ticket.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .purchasePrice(BigDecimal.valueOf(750.00))
                .qrCodeHash(UUID.randomUUID().toString())
                .status(TicketStatus.COMPLETED)
                .build();
        savedTicket.setId(ticketId);

        responseDto = TicketResponseDto.builder()
                .id(ticketId)
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .purchasePrice(BigDecimal.valueOf(750.00))
                .status(TicketStatus.COMPLETED)
                .seatCode("VIP-01")
                .eventName("Jazz Night")
                .build();

        requestDto = TicketPurchaseRequestDto.builder()
                .userId(userId)
                .seatId(seatId)
                .eventId(eventId)
                .build();
    }

    @Test
    @DisplayName("Başarılı el sıkışması: LOCKED koltuk SOLD olur, lockedBy/lockExpiresAt temizlenir ve bilet basılır")
    void executePurchase_WhenValidLockedSeat_ShouldSellSeatAndCreateTicket() {
        // GIVEN
        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(publishedEvent));
        given(seatRepository.save(any(Seat.class))).willAnswer(inv -> inv.getArgument(0));
        given(ticketRepository.save(any(Ticket.class))).willReturn(savedTicket);
        given(ticketMapper.toDetailedResponseDto(
                any(Ticket.class), anyString(), any(LocalDateTime.class), anyString(), anyString()
        )).willReturn(responseDto);

        // WHEN
        TicketResponseDto result = purchaseDelegate.executePurchaseTransaction(requestDto, userId, false);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getStatus()).isEqualTo(TicketStatus.COMPLETED);
        assertThat(lockedSeat.getStatus()).isEqualTo(SeatStatus.SOLD);
        assertThat(lockedSeat.getLockedBy()).isNull();
        assertThat(lockedSeat.getLockExpiresAt()).isNull();

        ArgumentCaptor<Ticket> ticketCaptor = ArgumentCaptor.forClass(Ticket.class);
        verify(ticketRepository).save(ticketCaptor.capture());
        assertThat(ticketCaptor.getValue().getPurchasePrice()).isEqualByComparingTo(BigDecimal.valueOf(750.00));
        verify(seatRepository).save(lockedSeat);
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
        given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(publishedEvent));

        // WHEN + THEN
        assertThatThrownBy(() -> purchaseDelegate.executePurchaseTransaction(requestDto, userId, false))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_NOT_LOCKED_FOR_PURCHASE));

        verify(ticketRepository, never()).save(any());
        verify(seatRepository, never()).save(any());
    }

    @Test
    @DisplayName("Süresi dolmuş kilit (isLockExpired): SEAT_LOCK_EXPIRED (409) fırlatır")
    void executePurchase_WhenLockExpired_ShouldThrowLockExpiredException() {
        // GIVEN
        lockedSeat.setLockExpiresAt(Instant.now().minusSeconds(5));

        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(publishedEvent));

        // WHEN + THEN
        assertThatThrownBy(() -> purchaseDelegate.executePurchaseTransaction(requestDto, userId, false))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_LOCK_EXPIRED));

        verify(ticketRepository, never()).save(any());
    }

    @Test
    @DisplayName("Başkasının kilitlediği koltukta SEAT_ALREADY_LOCKED_BY_OTHER (409) fırlatır")
    void executePurchase_WhenLockedByAnotherUser_ShouldThrowConflictException() {
        // GIVEN
        lockedSeat.setLockedBy(otherUserId);

        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(publishedEvent));

        // WHEN + THEN
        assertThatThrownBy(() -> purchaseDelegate.executePurchaseTransaction(requestDto, userId, false))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_ALREADY_LOCKED_BY_OTHER));

        verify(ticketRepository, never()).save(any());
    }

    @Test
    @DisplayName("IDOR Koruması: Farklı JWT kullanıcısı başkası adına bilet kesemez -> ACCESS_DENIED (403)")
    void executePurchase_WhenAuthenticatedUserDiffersFromRequestUser_ShouldThrowAccessDenied() {
        // WHEN + THEN
        assertThatThrownBy(() -> purchaseDelegate.executePurchaseTransaction(requestDto, otherUserId, false))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.ACCESS_DENIED));

        verify(userRepository, never()).findById(any());
        verify(ticketRepository, never()).save(any());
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
        given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(publishedEvent));

        // WHEN + THEN
        assertThatThrownBy(() -> purchaseDelegate.executePurchaseTransaction(requestDto, userId, false))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_ALREADY_RESERVED));

        verify(ticketRepository, never()).save(any());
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
        assertThatThrownBy(() -> purchaseDelegate.executePurchaseTransaction(requestDto, userId, false))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_NOT_FOUND));

        verify(ticketRepository, never()).save(any());
    }
}
