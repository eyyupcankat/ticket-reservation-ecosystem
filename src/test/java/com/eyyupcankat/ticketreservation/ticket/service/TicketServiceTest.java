package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketFilterRequestDto;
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
import static org.mockito.ArgumentMatchers.anyString;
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
    private SeatRepository seatRepository;

    @Mock
    private EventRepository eventRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private TicketMapper ticketMapper;

    @Mock
    private SecurityService securityService;

    @InjectMocks
    private TicketServiceImpl ticketService;

    private UUID ticketId;
    private UUID userId;
    private UUID seatId;
    private UUID eventId;

    private User userEntity;
    private Seat seatEntity;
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

        seatEntity = Seat.builder()
                .eventId(eventId)
                .seatCode("VIP-01")
                .price(BigDecimal.valueOf(500.00))
                .status(SeatStatus.AVAILABLE)
                .version(0L)
                .build();
        seatEntity.setId(seatId);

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
                .status(TicketStatus.COMPLETED)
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
                .build();
    }

    // ─── purchaseTicket ───────────────────────────────────────────────────────────

    @Test
    @DisplayName("purchaseTicket: Tüm iş kuralları sağlandığında bilet başarıyla satın alınır")
    void purchaseTicket_WhenAllConditionsMet_ShouldReturnTicketDto() {
        // GIVEN
        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(seatEntity));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));
        given(ticketRepository.save(any(Ticket.class))).willReturn(ticketEntity);
        given(ticketMapper.toDetailedResponseDto(
                any(Ticket.class), anyString(), any(LocalDateTime.class), anyString(), anyString()
        )).willReturn(ticketResponseDto);

        // WHEN
        TicketResponseDto result = ticketService.purchaseTicket(purchaseRequestDto);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getStatus()).isEqualTo(TicketStatus.COMPLETED);
        assertThat(result.getEventName()).isEqualTo("Summer Festival");
        assertThat(result.getSeatCode()).isEqualTo("VIP-01");

        // Koltuk SOLD statüsüne geçirilmiş mi?
        assertThat(seatEntity.getStatus()).isEqualTo(SeatStatus.SOLD);

        verify(ticketRepository).save(any(Ticket.class));
    }

    @Test
    @DisplayName("purchaseTicket: Fiyat seat entity'den alınır (Price Tampering koruması)")
    void purchaseTicket_ShouldUseSeatPriceNotClientPrice() {
        // GIVEN
        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(seatEntity));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));
        given(ticketRepository.save(any(Ticket.class))).willReturn(ticketEntity);
        given(ticketMapper.toDetailedResponseDto(
                any(), anyString(), any(), anyString(), anyString()
        )).willReturn(ticketResponseDto);

        // ArgumentCaptor ile save'e gönderilen Ticket entity'yi yakalıyoruz
        ArgumentCaptor<Ticket> ticketCaptor = ArgumentCaptor.forClass(Ticket.class);

        // WHEN
        ticketService.purchaseTicket(purchaseRequestDto);

        // THEN: Ticket entity'deki fiyat seat'ten gelmeli (500.00), DTO'dan değil
        verify(ticketRepository).save(ticketCaptor.capture());
        Ticket capturedTicket = ticketCaptor.getValue();
        assertThat(capturedTicket.getPurchasePrice()).isEqualByComparingTo(BigDecimal.valueOf(500.00));
    }

    @Test
    @DisplayName("purchaseTicket: Kullanıcı bulunamazsa USER_NOT_FOUND fırlatılır")
    void purchaseTicket_WhenUserNotFound_ShouldThrowBaseException() {
        // GIVEN
        given(userRepository.findById(userId)).willReturn(Optional.empty());

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.purchaseTicket(purchaseRequestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.USER_NOT_FOUND));

        verify(ticketRepository, never()).save(any());
    }

    @Test
    @DisplayName("purchaseTicket: Koltuk bulunamazsa SEAT_NOT_FOUND fırlatılır")
    void purchaseTicket_WhenSeatNotFound_ShouldThrowBaseException() {
        // GIVEN
        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.empty());

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.purchaseTicket(purchaseRequestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_NOT_FOUND));

        verify(ticketRepository, never()).save(any());
    }

    @Test
    @DisplayName("purchaseTicket: Etkinlik bulunamazsa EVENT_NOT_FOUND fırlatılır")
    void purchaseTicket_WhenEventNotFound_ShouldThrowBaseException() {
        // GIVEN
        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(seatEntity));
        given(eventRepository.findById(eventId)).willReturn(Optional.empty());

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.purchaseTicket(purchaseRequestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.EVENT_NOT_FOUND));
    }

    @Test
    @DisplayName("purchaseTicket: SUSPENDED durumundaki etkinliğe bilet satılamaz → EVENT_NOT_AVAILABLE_FOR_PURCHASE (409)")
    void purchaseTicket_WhenEventSuspended_ShouldThrowConflictException() {
        // GIVEN
        eventEntity.setStatus(EventStatus.SUSPENDED);
        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(seatEntity));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.purchaseTicket(purchaseRequestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.EVENT_NOT_AVAILABLE_FOR_PURCHASE));

        verify(ticketRepository, never()).save(any());
    }

    @Test
    @DisplayName("purchaseTicket: DRAFT durumundaki etkinliğe bilet satılamaz → EVENT_NOT_AVAILABLE_FOR_PURCHASE (409)")
    void purchaseTicket_WhenEventDraft_ShouldThrowConflictException() {
        // GIVEN
        eventEntity.setStatus(EventStatus.DRAFT);
        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(seatEntity));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.purchaseTicket(purchaseRequestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.EVENT_NOT_AVAILABLE_FOR_PURCHASE));

        verify(ticketRepository, never()).save(any());
    }

    @Test
    @DisplayName("purchaseTicket: LOCKED koltuk için SEAT_NOT_ELIGIBLE_FOR_LOCK fırlatılır (Çift Tıklama Senaryosu)")
    void purchaseTicket_WhenSeatIsLocked_ShouldThrowBaseException() {
        // GIVEN: Başkası ödeme ekranında (koltuk LOCKED)
        seatEntity.setStatus(SeatStatus.LOCKED);
        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(seatEntity));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.purchaseTicket(purchaseRequestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_NOT_ELIGIBLE_FOR_LOCK));

        verify(ticketRepository, never()).save(any());
    }

    @Test
    @DisplayName("purchaseTicket: SOLD koltuk için SEAT_ALREADY_RESERVED fırlatılır")
    void purchaseTicket_WhenSeatIsSold_ShouldThrowBaseException() {
        // GIVEN: Koltuk zaten satıldı
        seatEntity.setStatus(SeatStatus.SOLD);
        given(userRepository.findById(userId)).willReturn(Optional.of(userEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(seatEntity));
        given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.purchaseTicket(purchaseRequestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_ALREADY_RESERVED));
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
    @DisplayName("initiateRefund: COMPLETED bilet başarıyla REFUND_PENDING statüsüne geçer")
    void initiateRefund_WhenTicketIsCompleted_ShouldSetRefundPendingStatus() {
        // GIVEN
        ticketEntity.setStatus(TicketStatus.COMPLETED);
        given(ticketRepository.findById(ticketId)).willReturn(Optional.of(ticketEntity));
        given(ticketMapper.toResponseDto(any())).willReturn(
                TicketResponseDto.builder().id(ticketId).status(TicketStatus.REFUND_PENDING).build()
        );

        // WHEN
        TicketResponseDto result = ticketService.initiateRefund(ticketId);

        // THEN
        assertThat(result.getStatus()).isEqualTo(TicketStatus.REFUND_PENDING);
        // JPA Dirty Checking: Entity içinde status değişmiş mi?
        assertThat(ticketEntity.getStatus()).isEqualTo(TicketStatus.REFUND_PENDING);
    }

    @Test
    @DisplayName("initiateRefund: PENDING bilet CANCELLED statüsüne geçer ve bağlı koltuk AVAILABLE yapılır")
    void initiateRefund_WhenTicketIsPending_ShouldCancelTicketAndUnlockSeat() {
        // GIVEN
        ticketEntity.setStatus(TicketStatus.PENDING);
        seatEntity.setStatus(SeatStatus.LOCKED);

        given(ticketRepository.findById(ticketId)).willReturn(Optional.of(ticketEntity));
        given(seatRepository.findById(seatId)).willReturn(Optional.of(seatEntity));
        given(ticketMapper.toResponseDto(any())).willReturn(
                TicketResponseDto.builder().id(ticketId).status(TicketStatus.CANCELLED).build()
        );

        // WHEN
        TicketResponseDto result = ticketService.initiateRefund(ticketId);

        // THEN
        assertThat(result.getStatus()).isEqualTo(TicketStatus.CANCELLED);
        assertThat(ticketEntity.getStatus()).isEqualTo(TicketStatus.CANCELLED);
        assertThat(seatEntity.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
    }

    @Test
    @DisplayName("initiateRefund: COMPLETED veya PENDING olmayan bilet için PAYMENT_FAILED fırlatılır")
    void initiateRefund_WhenTicketIsAlreadyRefunded_ShouldThrowBaseException() {
        // GIVEN: Bilet zaten REFUNDED durumunda
        ticketEntity.setStatus(TicketStatus.REFUNDED);
        given(ticketRepository.findById(ticketId)).willReturn(Optional.of(ticketEntity));

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.initiateRefund(ticketId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.PAYMENT_FAILED));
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

