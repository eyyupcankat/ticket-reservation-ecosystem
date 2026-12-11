package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.lock.DistributedLockService;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.PaymentCompensationFailedEventPayload;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.TicketPurchasedEventPayload;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeResult;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundResult;
import com.eyyupcankat.ticketreservation.payment.enums.PayoutStatus;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentGatewayException;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentRejectedException;
import com.eyyupcankat.ticketreservation.payment.service.PaymentService;
import com.eyyupcankat.ticketreservation.pricing.service.PricingService;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.seat.service.SeatLockService;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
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
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.client.RedisException;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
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
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Aşama 6.5a 3 Fazlı Bilet Satın Alma Saga Orkestrasyonu ({@link OrderSagaOrchestratorImpl}) ve
 * kısa atomik veritabanı delegatörü ({@link TicketPurchaseTransactionDelegate}) için kapsamlı TDD birim testleri.
 *
 * <p><b>Test Edilen Kritik Kurallar:</b>
 * <ul>
 *   <li>Zero Lock/TX Starvation: Harici ödeme çağrıları ({@code charge} ve {@code refund})
 *       sırasında Redisson mutex'inin serbest olduğunun çağrı sırası ({@link InOrder}) ile doğrulanması.</li>
 *   <li>9:59 Ödeme Ek Süresi (Payment Grace Window): Kalan kilit süresi 2 dakikadan azsa DB ve Redis
 *       hold TTL'inin 120 saniyeye uzatılması.</li>
 *   <li>Kuruş kayıpsız %10 / %90 komisyon hesaplaması ({@code platformCommission + organizerNetAmount == purchasePrice}).</li>
 *   <li>Organizatör KYC eksikliği ({@code ORGANIZER_KYC_REQUIRED}) ve Partial Unique Index çakışması
 *       ({@code TICKET_PURCHASE_IN_PROGRESS}) fail-secure 409 Conflict yönetimi.</li>
 *   <li>Faz 2 ödeme hatalarında {@code PENDING -> CANCELLED} iptali ve orijinal istisnanın yeniden fırlatılması.</li>
 *   <li>Faz 3a kilit kaybı/DB hatalarında Faz 3b telafi iadesi ({@code refund}) ve telafi de başarısız olursa
 *       {@code PAYMENT_COMPENSATION_FAILED} outbox kaydı ile fail-secure hata iletimi.</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("OrderSagaOrchestrator & TicketPurchaseTransactionDelegate Unit Tests")
class OrderSagaOrchestratorTest {

    private UUID buyerId;
    private UUID organizerId;
    private UUID otherUserId;
    private UUID seatId;
    private UUID eventId;
    private UUID ticketId;
    private LocalDateTime eventDate;

    private User buyer;
    private User organizer;
    private Event publishedEvent;
    private Seat lockedSeat;
    private TicketPurchaseRequestDto requestDto;
    private PaymentChargeResult chargeResult;
    private TicketResponseDto completedResponseDto;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUpBaseFixtures() {
        buyerId = UUID.randomUUID();
        organizerId = UUID.randomUUID();
        otherUserId = UUID.randomUUID();
        seatId = UUID.randomUUID();
        eventId = UUID.randomUUID();
        ticketId = UUID.randomUUID();
        eventDate = LocalDateTime.now().plusDays(14);
        objectMapper = new ObjectMapper().findAndRegisterModules();

        buyer = User.builder()
                .email("buyer@example.com")
                .role(Role.USER)
                .build();
        buyer.setId(buyerId);

        organizer = User.builder()
                .email("organizer@example.com")
                .role(Role.ORGANIZER)
                .subMerchantKey("sub-merchant-key-001")
                .build();
        organizer.setId(organizerId);

        publishedEvent = Event.builder()
                .userId(organizerId)
                .name("Symphony Gala")
                .venueName("Zorlu PSM")
                .venueAddress("Istanbul")
                .date(eventDate)
                .status(EventStatus.PUBLISHED)
                .build();
        publishedEvent.setId(eventId);

        lockedSeat = Seat.builder()
                .eventId(eventId)
                .seatCode("A-12")
                .price(new BigDecimal("200.00"))
                .status(SeatStatus.LOCKED)
                .lockedBy(buyerId)
                .lockExpiresAt(Instant.now().plusSeconds(45))
                .version(1L)
                .build();
        lockedSeat.setId(seatId);
        lockedSeat.initSeatState();

        requestDto = TicketPurchaseRequestDto.builder()
                .userId(buyerId)
                .seatId(seatId)
                .eventId(eventId)
                .cardToken("tok_iyzico_sandbox_123")
                .currency("try")
                .build();

        chargeResult = new PaymentChargeResult(
                "pay-trans-999",
                "pay-item-888",
                new BigDecimal("199.99"),
                "TRY",
                Instant.now()
        );

        completedResponseDto = TicketResponseDto.builder()
                .id(ticketId)
                .userId(buyerId)
                .seatId(seatId)
                .eventId(eventId)
                .seatCode("A-12")
                .eventName("Symphony Gala")
                .venueName("Zorlu PSM")
                .purchasePrice(new BigDecimal("199.99"))
                .paymentTransId("pay-trans-999")
                .status(TicketStatus.COMPLETED)
                .build();
    }

    // ─── OrderSagaOrchestratorImpl Tests ────────────────────────────────────────

    @Nested
    @DisplayName("OrderSagaOrchestratorImpl (3-Phase Saga Flow & Compensation)")
    class OrchestratorTests {

        @Mock
        private SeatRepository seatRepository;

        @Mock
        private SecurityService securityService;

        @Mock
        private DistributedLockService distributedLockService;

        @Mock
        private TicketPurchaseTransactionDelegate purchaseTransactionDelegate;

        @Mock
        private PaymentService paymentService;

        @Mock
        private SeatLockService seatLockService;

        private OrderSagaOrchestratorImpl orchestrator;
        private PendingPurchaseContext sampleContextWithGraceExtension;

        @BeforeEach
        void setUpOrchestrator() {
            orchestrator = new OrderSagaOrchestratorImpl(
                    seatRepository,
                    securityService,
                    distributedLockService,
                    purchaseTransactionDelegate,
                    paymentService,
                    seatLockService
            );

            sampleContextWithGraceExtension = new PendingPurchaseContext(
                    ticketId,
                    seatId,
                    eventId,
                    buyerId,
                    "buyer@example.com",
                    "A-12",
                    "Symphony Gala",
                    eventDate,
                    "Zorlu PSM",
                    new BigDecimal("199.99"),
                    new BigDecimal("20.00"),
                    new BigDecimal("179.99"),
                    "sub-merchant-key-001",
                    true,
                    120L
            );
        }

        @Test
        @DisplayName("Mutlu Yol (3 Faz): Faz 1 grace window uzatır -> mutex serbestken Faz 2 charge -> Faz 3a finalize & evictHoldKey")
        @SuppressWarnings("unchecked")
        void purchaseTicket_HappyPath_ShouldExecuteThreePhasesWithMutexReleasedBeforePayment() {
            // GIVEN
            String expectedMutexKey = "lock:seat:" + seatId;
            given(seatRepository.existsById(seatId)).willReturn(true);
            given(securityService.getAuthenticatedUser()).willReturn(buyer);
            given(distributedLockService.executeWithLock(eq(expectedMutexKey), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(inv -> ((Supplier<?>) inv.getArgument(3)).get());
            given(purchaseTransactionDelegate.preparePendingTicket(requestDto, buyerId, false))
                    .willReturn(sampleContextWithGraceExtension);
            given(paymentService.charge(any(PaymentChargeRequest.class))).willReturn(chargeResult);
            given(purchaseTransactionDelegate.finalizeCompletedTicket(sampleContextWithGraceExtension, chargeResult))
                    .willReturn(completedResponseDto);

            // WHEN
            TicketResponseDto result = orchestrator.purchaseTicket(requestDto);

            // THEN
            assertThat(result).isSameAs(completedResponseDto);

            ArgumentCaptor<PaymentChargeRequest> chargeCaptor = ArgumentCaptor.forClass(PaymentChargeRequest.class);
            InOrder order = inOrder(
                    distributedLockService,
                    purchaseTransactionDelegate,
                    seatLockService,
                    paymentService
            );

            // Faz 1: Kısa mutex altında prepare + Redis hold uzatma
            order.verify(distributedLockService).executeWithLock(eq(expectedMutexKey), anyLong(), anyLong(), any(Supplier.class));
            order.verify(purchaseTransactionDelegate).preparePendingTicket(requestDto, buyerId, false);
            order.verify(seatLockService).extendHoldKey(seatId, buyerId, 120L);

            // Faz 2: Mutex serbest bırakıldıktan sonra harici ödeme çağrısı
            order.verify(paymentService).charge(chargeCaptor.capture());

            // Faz 3a: İkinci kısa mutex altında finalize + Redis hold temizliği
            order.verify(distributedLockService).executeWithLock(eq(expectedMutexKey), anyLong(), anyLong(), any(Supplier.class));
            order.verify(purchaseTransactionDelegate).finalizeCompletedTicket(sampleContextWithGraceExtension, chargeResult);
            order.verify(seatLockService).evictHoldKey(seatId);

            // PaymentChargeRequest sözleşme doğrulaması
            PaymentChargeRequest capturedCharge = chargeCaptor.getValue();
            assertThat(capturedCharge.conversationId()).isEqualTo(ticketId.toString());
            assertThat(capturedCharge.ticketId()).isEqualTo(ticketId);
            assertThat(capturedCharge.buyerId()).isEqualTo(buyerId);
            assertThat(capturedCharge.amount()).isEqualByComparingTo(new BigDecimal("199.99"));
            assertThat(capturedCharge.currency()).isEqualTo("TRY");
            assertThat(capturedCharge.cardToken()).isEqualTo("tok_iyzico_sandbox_123");
            assertThat(capturedCharge.subMerchantKey()).isEqualTo("sub-merchant-key-001");
            assertThat(capturedCharge.subMerchantPrice()).isEqualByComparingTo(new BigDecimal("179.99"));

            verify(paymentService, never()).refund(any());
            verify(purchaseTransactionDelegate, never()).cancelPendingTicket(any());
            verify(purchaseTransactionDelegate, never()).recordCompensationFailureOutbox(any(), anyString(), anyString());
        }

        @Test
        @DisplayName("Faz 1 KYC hatası (ORGANIZER_KYC_REQUIRED): 409 Conflict fırlatılır ve paymentService.charge hiç çağrılmaz")
        @SuppressWarnings("unchecked")
        void purchaseTicket_WhenOrganizerKycMissing_ShouldThrow409AndNeverCharge() {
            // GIVEN
            given(seatRepository.existsById(seatId)).willReturn(true);
            given(securityService.getAuthenticatedUser()).willReturn(buyer);
            given(distributedLockService.executeWithLock(anyString(), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(inv -> ((Supplier<?>) inv.getArgument(3)).get());
            given(purchaseTransactionDelegate.preparePendingTicket(requestDto, buyerId, false))
                    .willThrow(new BaseException(MessageType.ORGANIZER_KYC_REQUIRED));

            // WHEN + THEN
            assertThatThrownBy(() -> orchestrator.purchaseTicket(requestDto))
                    .isInstanceOf(BaseException.class)
                    .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                            .isEqualTo(MessageType.ORGANIZER_KYC_REQUIRED));

            verify(paymentService, never()).charge(any());
            verify(seatLockService, never()).extendHoldKey(any(), any(), anyLong());
            verify(seatLockService, never()).evictHoldKey(any());
        }

        @Test
        @DisplayName("Faz 2 PaymentRejectedException: PENDING bilet kısa mutex altında iptal edilir ve orijinal hata yeniden fırlatılır")
        @SuppressWarnings("unchecked")
        void purchaseTicket_WhenPaymentRejected_ShouldCancelPendingTicketAndRethrow() {
            // GIVEN
            String expectedMutexKey = "lock:seat:" + seatId;
            given(seatRepository.existsById(seatId)).willReturn(true);
            given(securityService.getAuthenticatedUser()).willReturn(buyer);
            given(distributedLockService.executeWithLock(eq(expectedMutexKey), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(inv -> ((Supplier<?>) inv.getArgument(3)).get());
            doAnswer(inv -> {
                ((Runnable) inv.getArgument(3)).run();
                return null;
            }).when(distributedLockService).executeWithLock(eq(expectedMutexKey), anyLong(), anyLong(), any(Runnable.class));

            given(purchaseTransactionDelegate.preparePendingTicket(requestDto, buyerId, false))
                    .willReturn(sampleContextWithGraceExtension);

            PaymentRejectedException rejectedEx = new PaymentRejectedException("10051", "Insufficient funds");
            given(paymentService.charge(any(PaymentChargeRequest.class))).willThrow(rejectedEx);

            // WHEN + THEN
            assertThatThrownBy(() -> orchestrator.purchaseTicket(requestDto))
                    .isSameAs(rejectedEx);

            verify(purchaseTransactionDelegate).cancelPendingTicket(ticketId);
            verify(paymentService, never()).refund(any());
            verify(purchaseTransactionDelegate, never()).finalizeCompletedTicket(any(), any());
        }

        @Test
        @DisplayName("Faz 2 PaymentGatewayException: PENDING bilet iptal edilir ve ağ geçidi hatası yeniden fırlatılır")
        @SuppressWarnings("unchecked")
        void purchaseTicket_WhenPaymentGatewayFails_ShouldCancelPendingTicketAndRethrow() {
            // GIVEN
            String expectedMutexKey = "lock:seat:" + seatId;
            given(seatRepository.existsById(seatId)).willReturn(true);
            given(securityService.getAuthenticatedUser()).willReturn(buyer);
            given(distributedLockService.executeWithLock(eq(expectedMutexKey), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(inv -> ((Supplier<?>) inv.getArgument(3)).get());
            doAnswer(inv -> {
                ((Runnable) inv.getArgument(3)).run();
                return null;
            }).when(distributedLockService).executeWithLock(eq(expectedMutexKey), anyLong(), anyLong(), any(Runnable.class));

            given(purchaseTransactionDelegate.preparePendingTicket(requestDto, buyerId, false))
                    .willReturn(sampleContextWithGraceExtension);

            PaymentGatewayException gatewayEx = new PaymentGatewayException("Iyzico read timeout");
            given(paymentService.charge(any(PaymentChargeRequest.class))).willThrow(gatewayEx);

            // WHEN + THEN
            assertThatThrownBy(() -> orchestrator.purchaseTicket(requestDto))
                    .isSameAs(gatewayEx);

            verify(purchaseTransactionDelegate).cancelPendingTicket(ticketId);
            verify(paymentService, never()).refund(any());
        }

        @Test
        @DisplayName("Faz 3a kilit kaybı/hatası: Mutex bırakıldıktan sonra Faz 3b refund + cancelPendingTicket çalışır ve Faz 3a hatası fırlatılır")
        @SuppressWarnings("unchecked")
        void purchaseTicket_WhenPhase3aFails_ShouldRefundOutsideMutexCancelTicketAndRethrow() {
            // GIVEN
            String expectedMutexKey = "lock:seat:" + seatId;
            given(seatRepository.existsById(seatId)).willReturn(true);
            given(securityService.getAuthenticatedUser()).willReturn(buyer);
            given(distributedLockService.executeWithLock(eq(expectedMutexKey), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(inv -> ((Supplier<?>) inv.getArgument(3)).get());
            given(purchaseTransactionDelegate.preparePendingTicket(requestDto, buyerId, false))
                    .willReturn(sampleContextWithGraceExtension);
            given(paymentService.charge(any(PaymentChargeRequest.class))).willReturn(chargeResult);

            BaseException phase3aEx = new BaseException(MessageType.SEAT_LOCK_EXPIRED, "A-12");
            given(purchaseTransactionDelegate.finalizeCompletedTicket(sampleContextWithGraceExtension, chargeResult))
                    .willThrow(phase3aEx);

            given(paymentService.refund(any(PaymentRefundRequest.class)))
                    .willReturn(new PaymentRefundResult("refund-123", "pay-trans-999", new BigDecimal("199.99"), Instant.now()));

            // WHEN + THEN
            assertThatThrownBy(() -> orchestrator.purchaseTicket(requestDto))
                    .isSameAs(phase3aEx);

            // Mutex yalnızca Faz 1 ve Faz 3a için çağrılmış olmalı (Faz 3b refund kilit DIŞINDA yürütülür)
            verify(distributedLockService, times(2))
                    .executeWithLock(eq(expectedMutexKey), anyLong(), anyLong(), any(Supplier.class));
            verify(distributedLockService, never())
                    .executeWithLock(anyString(), anyLong(), anyLong(), any(Runnable.class));

            ArgumentCaptor<PaymentRefundRequest> refundCaptor = ArgumentCaptor.forClass(PaymentRefundRequest.class);
            InOrder order = inOrder(purchaseTransactionDelegate, paymentService);
            order.verify(purchaseTransactionDelegate).finalizeCompletedTicket(sampleContextWithGraceExtension, chargeResult);
            order.verify(paymentService).refund(refundCaptor.capture());
            order.verify(purchaseTransactionDelegate).cancelPendingTicket(ticketId);

            PaymentRefundRequest capturedRefund = refundCaptor.getValue();
            assertThat(capturedRefund.conversationId()).isEqualTo("comp-" + ticketId);
            assertThat(capturedRefund.paymentTransId()).isEqualTo("pay-trans-999");
            assertThat(capturedRefund.paymentItemTransId()).isEqualTo("pay-item-888");
            assertThat(capturedRefund.amount()).isEqualByComparingTo(new BigDecimal("199.99"));
            assertThat(capturedRefund.currency()).isEqualTo("TRY");
            assertThat(capturedRefund.reason()).contains("Phase 3a");

            verify(purchaseTransactionDelegate, never()).recordCompensationFailureOutbox(any(), anyString(), anyString());
            verify(seatLockService, never()).evictHoldKey(any());
        }

        @Test
        @DisplayName("Faz 3b telafi iadesi de başarısız olursa: PAYMENT_COMPENSATION_FAILED outbox kaydedilir ve Faz 3a hatası fail-secure fırlatılır")
        @SuppressWarnings("unchecked")
        void purchaseTicket_WhenPhase3bRefundAlsoFails_ShouldRecordCompensationFailureOutboxAndRethrowPhase3aException() {
            // GIVEN
            String expectedMutexKey = "lock:seat:" + seatId;
            given(seatRepository.existsById(seatId)).willReturn(true);
            given(securityService.getAuthenticatedUser()).willReturn(buyer);
            given(distributedLockService.executeWithLock(eq(expectedMutexKey), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(inv -> ((Supplier<?>) inv.getArgument(3)).get());
            given(purchaseTransactionDelegate.preparePendingTicket(requestDto, buyerId, false))
                    .willReturn(sampleContextWithGraceExtension);
            given(paymentService.charge(any(PaymentChargeRequest.class))).willReturn(chargeResult);

            RuntimeException phase3aDbError = new RuntimeException("DB connection lost during Phase 3a");
            given(purchaseTransactionDelegate.finalizeCompletedTicket(sampleContextWithGraceExtension, chargeResult))
                    .willThrow(phase3aDbError);

            given(paymentService.refund(any(PaymentRefundRequest.class)))
                    .willThrow(new PaymentGatewayException("Iyzico refund endpoint 503"));

            // WHEN + THEN
            assertThatThrownBy(() -> orchestrator.purchaseTicket(requestDto))
                    .isSameAs(phase3aDbError);

            verify(purchaseTransactionDelegate).recordCompensationFailureOutbox(
                    eq(sampleContextWithGraceExtension),
                    eq("pay-trans-999"),
                    eq("Iyzico refund endpoint 503")
            );
            verify(purchaseTransactionDelegate, never()).cancelPendingTicket(any());
        }

        @Test
        @DisplayName("Faz 3a post-commit evictHoldKey Redis hatası: DB commit edildiği için telafi iadesi tetiklenmez ve COMPLETED bilet döner")
        @SuppressWarnings("unchecked")
        void purchaseTicket_WhenPostCommitEvictHoldKeyFails_ShouldReturnCompletedTicketWithoutRefund() {
            // GIVEN
            String expectedMutexKey = "lock:seat:" + seatId;
            given(seatRepository.existsById(seatId)).willReturn(true);
            given(securityService.getAuthenticatedUser()).willReturn(buyer);
            given(distributedLockService.executeWithLock(eq(expectedMutexKey), anyLong(), anyLong(), any(Supplier.class)))
                    .willAnswer(inv -> ((Supplier<?>) inv.getArgument(3)).get());
            given(purchaseTransactionDelegate.preparePendingTicket(requestDto, buyerId, false))
                    .willReturn(sampleContextWithGraceExtension);
            given(paymentService.charge(any(PaymentChargeRequest.class))).willReturn(chargeResult);
            given(purchaseTransactionDelegate.finalizeCompletedTicket(sampleContextWithGraceExtension, chargeResult))
                    .willReturn(completedResponseDto);
            doThrow(new RedisException("Redis evict timeout")).when(seatLockService).evictHoldKey(seatId);

            // WHEN
            TicketResponseDto result = orchestrator.purchaseTicket(requestDto);

            // THEN: DB commit edildiği için ücretsiz bilet/refund hatası oluşmamalı
            assertThat(result).isSameAs(completedResponseDto);
            verify(paymentService, never()).refund(any());
            verify(purchaseTransactionDelegate, never()).cancelPendingTicket(any());
            verify(purchaseTransactionDelegate, never()).recordCompensationFailureOutbox(any(), anyString(), anyString());
        }

        @Test
        @DisplayName("Fail-Fast: Null istek veya eksik ID durumunda kilit açılmadan INVALID_LOCK_PARAMETER fırlatılır")
        @SuppressWarnings("unchecked")
        void purchaseTicket_WhenRequestHasNullSeatId_ShouldFailFastWithoutLock() {
            TicketPurchaseRequestDto invalidRequest = TicketPurchaseRequestDto.builder()
                    .userId(buyerId)
                    .seatId(null)
                    .eventId(eventId)
                    .cardToken("tok_test")
                    .build();

            assertThatThrownBy(() -> orchestrator.purchaseTicket(invalidRequest))
                    .isInstanceOf(BaseException.class)
                    .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                            .isEqualTo(MessageType.INVALID_LOCK_PARAMETER));

            verify(distributedLockService, never()).executeWithLock(anyString(), anyLong(), anyLong(), any(Supplier.class));
        }

        @Test
        @DisplayName("Fail-Fast: Veritabanında olmayan seatId için kilit açılmadan SEAT_NOT_FOUND fırlatılır")
        @SuppressWarnings("unchecked")
        void purchaseTicket_WhenSeatNotFound_ShouldFailFastWithoutLock() {
            given(seatRepository.existsById(seatId)).willReturn(false);

            assertThatThrownBy(() -> orchestrator.purchaseTicket(requestDto))
                    .isInstanceOf(BaseException.class)
                    .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                            .isEqualTo(MessageType.SEAT_NOT_FOUND));

            verify(distributedLockService, never()).executeWithLock(anyString(), anyLong(), anyLong(), any(Supplier.class));
        }
    }

    // ─── TicketPurchaseTransactionDelegate Tests ────────────────────────────────

    @Nested
    @DisplayName("TicketPurchaseTransactionDelegate (Phase 1, Phase 3a & Phase 3b DB Units)")
    class DelegateTests {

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

        private TicketPurchaseTransactionDelegate delegate;

        @BeforeEach
        void setUpDelegate() {
            delegate = new TicketPurchaseTransactionDelegate(
                    ticketRepository,
                    seatRepository,
                    eventRepository,
                    userRepository,
                    outboxEventRepository,
                    pricingService,
                    ticketMapper,
                    objectMapper
            );
        }

        @Test
        @DisplayName("Faz 1 (preparePendingTicket): KYC doğrulanır, <2dk kilit 120s uzatılır, %10/%90 kuruş-tam komisyon ve PENDING bilet yazılır")
        void preparePendingTicket_WhenValidAndHoldBelowTwoMinutes_ShouldExtendHoldAndComputeExactCommission() {
            // GIVEN: Kalan süre 45 saniye (< 120s), dinamik fiyat 199.99 TL
            Instant beforeCall = Instant.now();
            given(userRepository.findById(buyerId)).willReturn(Optional.of(buyer));
            given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
            given(eventRepository.findById(eventId)).willReturn(Optional.of(publishedEvent));
            given(userRepository.findById(organizerId)).willReturn(Optional.of(organizer));
            given(seatRepository.save(any(Seat.class))).willAnswer(inv -> inv.getArgument(0));
            given(pricingService.calculateDynamicSeatPrice(seatId)).willReturn(new BigDecimal("199.99"));
            given(ticketRepository.saveAndFlush(any(Ticket.class))).willAnswer(inv -> {
                Ticket t = inv.getArgument(0);
                t.setId(ticketId);
                return t;
            });

            // WHEN
            PendingPurchaseContext ctx = delegate.preparePendingTicket(requestDto, buyerId, false);

            // THEN: 9:59 Grace Window uygulandı
            assertThat(ctx.holdExtended()).isTrue();
            assertThat(ctx.extendedTtlSeconds()).isEqualTo(120L);
            assertThat(lockedSeat.getLockExpiresAt()).isAfterOrEqualTo(beforeCall.plusSeconds(119));
            verify(seatRepository).save(lockedSeat);

            // Kuruş kayıpsız %10 / %90 komisyon doğrulaması: 199.99 * 0.10 = 20.00, net = 179.99, toplam = 199.99
            assertThat(ctx.purchasePrice()).isEqualByComparingTo(new BigDecimal("199.99"));
            assertThat(ctx.platformCommission()).isEqualByComparingTo(new BigDecimal("20.00"));
            assertThat(ctx.organizerNetAmount()).isEqualByComparingTo(new BigDecimal("179.99"));
            assertThat(ctx.platformCommission().add(ctx.organizerNetAmount()))
                    .isEqualByComparingTo(ctx.purchasePrice());
            assertThat(ctx.subMerchantKey()).isEqualTo("sub-merchant-key-001");

            // PENDING bilet ve nullable QR hash doğrulaması
            ArgumentCaptor<Ticket> ticketCaptor = ArgumentCaptor.forClass(Ticket.class);
            verify(ticketRepository).saveAndFlush(ticketCaptor.capture());
            Ticket persisted = ticketCaptor.getValue();
            assertThat(persisted.getStatus()).isEqualTo(TicketStatus.PENDING);
            assertThat(persisted.getPayoutStatus()).isEqualTo(PayoutStatus.HELD);
            assertThat(persisted.getQrCodeHash()).isNull();
            assertThat(persisted.getPlatformCommission()).isEqualByComparingTo(new BigDecimal("20.00"));
            assertThat(persisted.getOrganizerNetAmount()).isEqualByComparingTo(new BigDecimal("179.99"));
        }

        @Test
        @DisplayName("Faz 1 (preparePendingTicket): Kalan kilit süresi >= 2dk ise hold uzatılmaz")
        void preparePendingTicket_WhenHoldAboveTwoMinutes_ShouldNotExtendHold() {
            // GIVEN: Kalan süre 500 saniye (>= 120s)
            lockedSeat.setLockExpiresAt(Instant.now().plusSeconds(500));
            given(userRepository.findById(buyerId)).willReturn(Optional.of(buyer));
            given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
            given(eventRepository.findById(eventId)).willReturn(Optional.of(publishedEvent));
            given(userRepository.findById(organizerId)).willReturn(Optional.of(organizer));
            given(pricingService.calculateDynamicSeatPrice(seatId)).willReturn(new BigDecimal("100.00"));
            given(ticketRepository.saveAndFlush(any(Ticket.class))).willAnswer(inv -> {
                Ticket t = inv.getArgument(0);
                t.setId(ticketId);
                return t;
            });

            // WHEN
            PendingPurchaseContext ctx = delegate.preparePendingTicket(requestDto, buyerId, false);

            // THEN
            assertThat(ctx.holdExtended()).isFalse();
            assertThat(ctx.extendedTtlSeconds()).isZero();
            verify(seatRepository, never()).save(any());
        }

        @Test
        @DisplayName("Faz 1 (preparePendingTicket): Organizatör subMerchantKey eksikse ORGANIZER_KYC_REQUIRED (409) fırlatılır")
        void preparePendingTicket_WhenOrganizerSubMerchantKeyMissing_ShouldThrowOrganizerKycRequired() {
            // GIVEN
            organizer.setSubMerchantKey("   ");
            given(userRepository.findById(buyerId)).willReturn(Optional.of(buyer));
            given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
            given(eventRepository.findById(eventId)).willReturn(Optional.of(publishedEvent));
            given(userRepository.findById(organizerId)).willReturn(Optional.of(organizer));

            // WHEN + THEN
            assertThatThrownBy(() -> delegate.preparePendingTicket(requestDto, buyerId, false))
                    .isInstanceOf(BaseException.class)
                    .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                            .isEqualTo(MessageType.ORGANIZER_KYC_REQUIRED));

            verify(ticketRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Faz 1 (preparePendingTicket): Partial Unique Index çakışmasında (DataIntegrityViolationException) TICKET_PURCHASE_IN_PROGRESS (409) fırlatılır")
        void preparePendingTicket_WhenPartialUniqueIndexViolated_ShouldThrowTicketPurchaseInProgress() {
            // GIVEN
            lockedSeat.setLockExpiresAt(Instant.now().plusSeconds(500));
            given(userRepository.findById(buyerId)).willReturn(Optional.of(buyer));
            given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
            given(eventRepository.findById(eventId)).willReturn(Optional.of(publishedEvent));
            given(userRepository.findById(organizerId)).willReturn(Optional.of(organizer));
            given(pricingService.calculateDynamicSeatPrice(seatId)).willReturn(new BigDecimal("250.00"));
            given(ticketRepository.saveAndFlush(any(Ticket.class)))
                    .willThrow(new DataIntegrityViolationException("duplicate key violates uk_tickets_active_seat"));

            // WHEN + THEN
            assertThatThrownBy(() -> delegate.preparePendingTicket(requestDto, buyerId, false))
                    .isInstanceOf(BaseException.class)
                    .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                            .isEqualTo(MessageType.TICKET_PURCHASE_IN_PROGRESS));
        }

        @Test
        @DisplayName("Faz 3a (finalizeCompletedTicket): 256-bit SecureRandom QR hash üretilir, koltuk SOLD yapılır ve TICKET_PURCHASED outbox yazılır")
        void finalizeCompletedTicket_WhenLockStillValid_ShouldCompleteTicketSellSeatAndWriteOutbox() throws Exception {
            // GIVEN
            PendingPurchaseContext ctx = new PendingPurchaseContext(
                    ticketId, seatId, eventId, buyerId, "buyer@example.com",
                    "A-12", "Symphony Gala", eventDate, "Zorlu PSM",
                    new BigDecimal("199.99"), new BigDecimal("20.00"), new BigDecimal("179.99"),
                    "sub-merchant-key-001", false, 0L
            );
            Ticket pendingTicket = Ticket.builder()
                    .userId(buyerId)
                    .seatId(seatId)
                    .eventId(eventId)
                    .purchasePrice(new BigDecimal("199.99"))
                    .platformCommission(new BigDecimal("20.00"))
                    .organizerNetAmount(new BigDecimal("179.99"))
                    .status(TicketStatus.PENDING)
                    .payoutStatus(PayoutStatus.HELD)
                    .build();
            pendingTicket.setId(ticketId);

            given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(pendingTicket));
            given(ticketRepository.save(any(Ticket.class))).willAnswer(inv -> inv.getArgument(0));
            given(seatRepository.save(any(Seat.class))).willAnswer(inv -> inv.getArgument(0));
            given(ticketMapper.toDetailedResponseDto(
                    any(Ticket.class), eq("Symphony Gala"), eq(eventDate), eq("Zorlu PSM"), eq("A-12")
            )).willReturn(completedResponseDto);

            // WHEN
            TicketResponseDto result = delegate.finalizeCompletedTicket(ctx, chargeResult);

            // THEN
            assertThat(result).isSameAs(completedResponseDto);
            assertThat(pendingTicket.getStatus()).isEqualTo(TicketStatus.COMPLETED);
            assertThat(pendingTicket.getPaymentTransId()).isEqualTo("pay-trans-999");
            assertThat(pendingTicket.getPaymentItemTransId()).isEqualTo("pay-item-888");
            assertThat(pendingTicket.getPayoutStatus()).isEqualTo(PayoutStatus.HELD);

            // 256-bit (32 byte) URL-safe Base64 (padding'siz) QR hash kontrolü
            assertThat(pendingTicket.getQrCodeHash()).isNotBlank();
            byte[] decodedQrBytes = Base64.getUrlDecoder().decode(pendingTicket.getQrCodeHash());
            assertThat(decodedQrBytes).hasSize(32);

            // Koltuk State Pattern geçişi (LOCKED -> SOLD)
            assertThat(lockedSeat.getStatus()).isEqualTo(SeatStatus.SOLD);
            assertThat(lockedSeat.getLockedBy()).isNull();
            assertThat(lockedSeat.getLockExpiresAt()).isNull();
            verify(seatRepository).save(lockedSeat);

            // Atomik TICKET_PURCHASED Outbox kaydı
            ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
            verify(outboxEventRepository).save(outboxCaptor.capture());
            OutboxEvent savedOutbox = outboxCaptor.getValue();
            assertThat(savedOutbox.getAggregateType()).isEqualTo("TICKET");
            assertThat(savedOutbox.getAggregateId()).isEqualTo(ticketId);
            assertThat(savedOutbox.getEventType()).isEqualTo(OutboxEventType.TICKET_PURCHASED);

            TicketPurchasedEventPayload payload = objectMapper.readValue(
                    savedOutbox.getPayloadJson(), TicketPurchasedEventPayload.class);
            assertThat(payload.ticketId()).isEqualTo(ticketId);
            assertThat(payload.eventId()).isEqualTo(eventId);
            assertThat(payload.seatId()).isEqualTo(seatId);
            assertThat(payload.seatCode()).isEqualTo("A-12");
            assertThat(payload.userEmail()).isEqualTo("buyer@example.com");
            assertThat(payload.purchasePrice()).isEqualByComparingTo(new BigDecimal("199.99"));
        }

        @Test
        @DisplayName("Faz 3a (finalizeCompletedTicket): Faz 2 sırasında koltuk kilidi başka kullanıcıya geçtiyse koltuğa dokunmadan SEAT_LOCK_EXPIRED fırlatır")
        void finalizeCompletedTicket_WhenSeatLockStolenDuringPhase2_ShouldThrowSeatLockExpiredWithoutMutatingSeat() {
            // GIVEN
            lockedSeat.setLockedBy(otherUserId);
            PendingPurchaseContext ctx = new PendingPurchaseContext(
                    ticketId, seatId, eventId, buyerId, "buyer@example.com",
                    "A-12", "Symphony Gala", eventDate, "Zorlu PSM",
                    new BigDecimal("199.99"), new BigDecimal("20.00"), new BigDecimal("179.99"),
                    "sub-merchant-key-001", false, 0L
            );
            Ticket pendingTicket = Ticket.builder().status(TicketStatus.PENDING).build();
            pendingTicket.setId(ticketId);

            given(seatRepository.findById(seatId)).willReturn(Optional.of(lockedSeat));
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(pendingTicket));

            // WHEN + THEN
            assertThatThrownBy(() -> delegate.finalizeCompletedTicket(ctx, chargeResult))
                    .isInstanceOf(BaseException.class)
                    .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                            .isEqualTo(MessageType.SEAT_LOCK_EXPIRED));

            assertThat(lockedSeat.getStatus()).isEqualTo(SeatStatus.LOCKED);
            assertThat(lockedSeat.getLockedBy()).isEqualTo(otherUserId);
            verify(seatRepository, never()).save(any());
            verify(ticketRepository, never()).save(any());
            verify(outboxEventRepository, never()).save(any());
        }

        @Test
        @DisplayName("Faz 3b (cancelPendingTicket): PENDING bileti CANCELLED yapar; COMPLETED bilete dokunmaz")
        void cancelPendingTicket_ShouldCancelOnlyWhenPending() {
            // GIVEN: PENDING bilet
            Ticket pendingTicket = Ticket.builder().status(TicketStatus.PENDING).build();
            pendingTicket.setId(ticketId);
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(pendingTicket));

            // WHEN
            delegate.cancelPendingTicket(ticketId);

            // THEN
            assertThat(pendingTicket.getStatus()).isEqualTo(TicketStatus.CANCELLED);
            verify(ticketRepository).save(pendingTicket);

            // GIVEN: COMPLETED bilet (idempotent koruma)
            UUID completedId = UUID.randomUUID();
            Ticket completedTicket = Ticket.builder().status(TicketStatus.COMPLETED).build();
            completedTicket.setId(completedId);
            given(ticketRepository.findById(completedId)).willReturn(Optional.of(completedTicket));

            // WHEN
            delegate.cancelPendingTicket(completedId);

            // THEN
            assertThat(completedTicket.getStatus()).isEqualTo(TicketStatus.COMPLETED);
            verify(ticketRepository, never()).save(completedTicket);
        }

        @Test
        @DisplayName("Faz 3b (recordCompensationFailureOutbox): PENDING bileti iptal eder ve yüksek öncelikli PAYMENT_COMPENSATION_FAILED outbox yazar")
        void recordCompensationFailureOutbox_ShouldCancelTicketAndSaveHighPriorityOutboxEvent() throws Exception {
            // GIVEN
            PendingPurchaseContext ctx = new PendingPurchaseContext(
                    ticketId, seatId, eventId, buyerId, "buyer@example.com",
                    "A-12", "Symphony Gala", eventDate, "Zorlu PSM",
                    new BigDecimal("199.99"), new BigDecimal("20.00"), new BigDecimal("179.99"),
                    "sub-merchant-key-001", false, 0L
            );
            Ticket pendingTicket = Ticket.builder().status(TicketStatus.PENDING).build();
            pendingTicket.setId(ticketId);
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(pendingTicket));

            // WHEN
            delegate.recordCompensationFailureOutbox(ctx, "pay-trans-999", "Refund gateway timeout");

            // THEN
            assertThat(pendingTicket.getStatus()).isEqualTo(TicketStatus.CANCELLED);
            verify(ticketRepository).save(pendingTicket);

            ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
            verify(outboxEventRepository).save(outboxCaptor.capture());
            OutboxEvent savedOutbox = outboxCaptor.getValue();
            assertThat(savedOutbox.getAggregateType()).isEqualTo("PAYMENT");
            assertThat(savedOutbox.getAggregateId()).isEqualTo(ticketId);
            assertThat(savedOutbox.getEventType()).isEqualTo(OutboxEventType.PAYMENT_COMPENSATION_FAILED);
            assertThat(savedOutbox.getPriority()).isEqualTo(10);

            PaymentCompensationFailedEventPayload payload = objectMapper.readValue(
                    savedOutbox.getPayloadJson(), PaymentCompensationFailedEventPayload.class);
            assertThat(payload.ticketId()).isEqualTo(ticketId);
            assertThat(payload.seatId()).isEqualTo(seatId);
            assertThat(payload.userId()).isEqualTo(buyerId);
            assertThat(payload.paymentTransId()).isEqualTo("pay-trans-999");
            assertThat(payload.reason()).isEqualTo("Refund gateway timeout");
        }
    }
}
