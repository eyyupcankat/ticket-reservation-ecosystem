package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.lock.DistributedLockService;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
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
    private TicketMapper ticketMapper;

    @Mock
    private SecurityService securityService;

    @Mock
    private DistributedLockService distributedLockService;

    @Mock
    private TicketPurchaseTransactionDelegate purchaseTransactionDelegate;

    @Mock
    private RedissonClient redissonClient;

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

    // ─── purchaseTicket (Orchestration) ───────────────────────────────────────────

    @Test
    @DisplayName("purchaseTicket: Dağıtık kilit altında delegate çalışır ve Redis hold key temizlenir")
    @SuppressWarnings("unchecked")
    void purchaseTicket_ShouldExecuteUnderDistributedLockAndDeleteHoldKey() {
        // GIVEN
        RBucket<Object> holdBucket = mock(RBucket.class);
        given(seatRepository.existsById(seatId)).willReturn(true);
        given(securityService.getAuthenticatedUser()).willReturn(userEntity);
        given(distributedLockService.executeWithLock(anyString(), anyLong(), anyLong(), any(Supplier.class)))
                .willAnswer(invocation -> {
                    Supplier<TicketResponseDto> supplier = invocation.getArgument(3);
                    return supplier.get();
                });
        given(purchaseTransactionDelegate.executePurchaseTransaction(purchaseRequestDto, userId, false))
                .willReturn(ticketResponseDto);
        doReturn(holdBucket).when(redissonClient).getBucket("hold:seat:" + seatId);

        // WHEN
        TicketResponseDto result = ticketService.purchaseTicket(purchaseRequestDto);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getStatus()).isEqualTo(TicketStatus.COMPLETED);
        verify(distributedLockService).executeWithLock(eq("lock:seat:" + seatId), anyLong(), anyLong(), any(Supplier.class));
        verify(purchaseTransactionDelegate).executePurchaseTransaction(purchaseRequestDto, userId, false);
        verify(holdBucket).delete();
    }

    @Test
    @DisplayName("purchaseTicket: Delegate hata fırlattığında Redis hold key silinmez")
    @SuppressWarnings("unchecked")
    void purchaseTicket_WhenDelegateThrows_ShouldNotDeleteHoldKey() {
        // GIVEN
        given(seatRepository.existsById(seatId)).willReturn(true);
        given(securityService.getAuthenticatedUser()).willReturn(userEntity);
        given(distributedLockService.executeWithLock(anyString(), anyLong(), anyLong(), any(Supplier.class)))
                .willAnswer(invocation -> {
                    Supplier<TicketResponseDto> supplier = invocation.getArgument(3);
                    return supplier.get();
                });
        given(purchaseTransactionDelegate.executePurchaseTransaction(purchaseRequestDto, userId, false))
                .willThrow(new BaseException(MessageType.SEAT_NOT_LOCKED_FOR_PURCHASE, "VIP-01", "AVAILABLE"));

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.purchaseTicket(purchaseRequestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_NOT_LOCKED_FOR_PURCHASE));

        verify(redissonClient, never()).getBucket(anyString());
    }

    @Test
    @DisplayName("purchaseTicket: seatId null olduğunda dağıtık kilit açılmadan INVALID_LOCK_PARAMETER fırlatılır")
    @SuppressWarnings("unchecked")
    void purchaseTicket_WhenSeatIdNull_ShouldThrowInvalidLockParameter() {
        // GIVEN
        TicketPurchaseRequestDto invalidRequest = TicketPurchaseRequestDto.builder()
                .userId(userId)
                .seatId(null)
                .eventId(eventId)
                .build();

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.purchaseTicket(invalidRequest))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.INVALID_LOCK_PARAMETER));

        verify(distributedLockService, never()).executeWithLock(anyString(), anyLong(), anyLong(), any(Supplier.class));
    }

    @Test
    @DisplayName("purchaseTicket: Veritabanında olmayan seatId için dağıtık kilit açılmadan SEAT_NOT_FOUND fırlatılır")
    @SuppressWarnings("unchecked")
    void purchaseTicket_WhenSeatDoesNotExist_ShouldThrowSeatNotFoundWithoutLocking() {
        // GIVEN
        given(seatRepository.existsById(seatId)).willReturn(false);

        // WHEN + THEN
        assertThatThrownBy(() -> ticketService.purchaseTicket(purchaseRequestDto))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_NOT_FOUND));

        verify(distributedLockService, never()).executeWithLock(anyString(), anyLong(), anyLong(), any(Supplier.class));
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

