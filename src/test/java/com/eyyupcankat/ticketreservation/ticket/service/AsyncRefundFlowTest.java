package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.notification.kafka.KafkaConsumerIdempotencyService;
import com.eyyupcankat.ticketreservation.notification.kafka.NonRetryableKafkaMessageException;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.TicketRefundRequestedEventPayload;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.TicketRefundedEventPayload;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundResult;
import com.eyyupcankat.ticketreservation.payment.enums.PayoutStatus;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentGatewayException;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentRejectedException;
import com.eyyupcankat.ticketreservation.payment.service.PaymentService;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.seat.service.SeatLockService;
import com.eyyupcankat.ticketreservation.ticket.dto.RefundRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxStatus;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.ticket.kafka.RefundEventConsumer;
import com.eyyupcankat.ticketreservation.ticket.mapper.TicketMapper;
import com.eyyupcankat.ticketreservation.ticket.repository.OutboxEventRepository;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Aşama 6.5b Asenkron Bilet İade ve Olay Koreografisi (Async Ticket Refund &amp; Event Choreography)
 * için kapsamlı TDD birim test paketi.
 *
 * <p><b>Test Edilen Bileşenler ve Kritik Kurallar:</b>
 * <ul>
 *   <li>{@link TicketServiceImpl#initiateRefund(UUID, RefundRequestDto)}:
 *       Yalnızca {@code COMPLETED} + {@code PayoutStatus.HELD} biletlerin kabulü, etkinlik
 *       durumu/tarih kuralları ({@code PUBLISHED} gelecekte olmalı, {@code CANCELLED}/{@code SUSPENDED}
 *       tarihten bağımsız serbest, {@code COMPLETED}/{@code DRAFT} 409 Conflict), {@code REFUND_PENDING}
 *       geçişi ve atomik {@code TicketRefundRequestedEvent} Outbox yazımı.</li>
 *   <li>{@link RefundEventConsumer#onTicketRefundRequested(String, String)}:
 *       İki aşamalı Redis + DB idempotency, TX dışı deterministik {@code PaymentService.refund},
 *       5xx ağ geçidi kesintisinde kilit serbest bırakma ve yeniden fırlatma (Kafka retry/DLT),
 *       "already refunded" yanıtlarının idempotent başarı sayılması, gerçek 4xx redlerde
 *       {@code REFUND_FAILED} + koltuğun {@code SOLD} bırakılması, başarıda {@code REFUNDED} +
 *       {@code PayoutStatus.REFUNDED} + {@code seat.releaseForRefund()} + {@code TicketRefundedEvent}
 *       outbox + post-commit {@code evictHoldKey}, poison-pill ({@link NonRetryableKafkaMessageException}) yönetimi.</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Stage 6.5b - Async Refund Flow & Event Choreography Unit Tests")
class AsyncRefundFlowTest {

    private UUID ticketId;
    private UUID seatId;
    private UUID eventId;
    private UUID userId;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUpSharedFixtures() {
        ticketId = UUID.randomUUID();
        seatId = UUID.randomUUID();
        eventId = UUID.randomUUID();
        userId = UUID.randomUUID();
        objectMapper = new ObjectMapper().findAndRegisterModules();
    }

    // ─── TicketServiceImpl#initiateRefund Tests ──────────────────────────────────

    @Nested
    @DisplayName("TicketServiceImpl#initiateRefund (Eligibility Guards & Atomic Outbox)")
    class InitiateRefundTests {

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

        private TicketServiceImpl ticketService;
        private Ticket completedTicket;
        private Event futurePublishedEvent;

        @BeforeEach
        void setUpService() {
            ticketService = new TicketServiceImpl(
                    ticketRepository,
                    eventRepository,
                    outboxEventRepository,
                    ticketMapper,
                    securityService,
                    orderSagaOrchestrator,
                    objectMapper
            );

            completedTicket = Ticket.builder()
                    .userId(userId)
                    .seatId(seatId)
                    .eventId(eventId)
                    .purchasePrice(new BigDecimal("425.50"))
                    .paymentTransId("iyz-pay-777")
                    .paymentItemTransId("iyz-item-888")
                    .qrCodeHash("qr-hash-valid")
                    .status(TicketStatus.COMPLETED)
                    .payoutStatus(PayoutStatus.HELD)
                    .build();
            completedTicket.setId(ticketId);

            futurePublishedEvent = Event.builder()
                    .userId(UUID.randomUUID())
                    .name("Jazz Night 2026")
                    .venueName("Zorlu PSM")
                    .venueAddress("Istanbul")
                    .date(LocalDateTime.now().plusDays(10))
                    .status(EventStatus.PUBLISHED)
                    .build();
            futurePublishedEvent.setId(eventId);
        }

        @Test
        @DisplayName("Mutlu Yol: COMPLETED + HELD + gelecekteki PUBLISHED etkinlik -> REFUND_PENDING + TicketRefundRequestedEvent Outbox")
        void initiateRefund_WhenEligible_ShouldSetRefundPendingAndSaveOutboxWithPayload() throws Exception {
            // GIVEN
            RefundRequestDto requestDto = RefundRequestDto.builder()
                    .reason("  Schedule conflict  ")
                    .build();
            TicketResponseDto expectedDto = TicketResponseDto.builder()
                    .id(ticketId)
                    .status(TicketStatus.REFUND_PENDING)
                    .build();

            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(completedTicket));
            given(eventRepository.findById(eventId)).willReturn(Optional.of(futurePublishedEvent));
            given(ticketMapper.toResponseDto(completedTicket)).willReturn(expectedDto);

            // WHEN
            TicketResponseDto result = ticketService.initiateRefund(ticketId, requestDto);

            // THEN
            assertThat(result).isSameAs(expectedDto);
            assertThat(completedTicket.getStatus()).isEqualTo(TicketStatus.REFUND_PENDING);
            verify(ticketRepository).save(completedTicket);

            ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
            verify(outboxEventRepository).save(outboxCaptor.capture());

            OutboxEvent savedOutbox = outboxCaptor.getValue();
            assertThat(savedOutbox.getAggregateType()).isEqualTo("TICKET");
            assertThat(savedOutbox.getAggregateId()).isEqualTo(ticketId);
            assertThat(savedOutbox.getEventType()).isEqualTo(OutboxEventType.TICKET_REFUND_REQUESTED);
            assertThat(savedOutbox.getStatus()).isEqualTo(OutboxStatus.PENDING);
            assertThat(savedOutbox.getPriority()).isEqualTo(0);

            TicketRefundRequestedEventPayload payload = objectMapper.readValue(
                    savedOutbox.getPayloadJson(), TicketRefundRequestedEventPayload.class);
            assertThat(payload.ticketId()).isEqualTo(ticketId);
            assertThat(payload.seatId()).isEqualTo(seatId);
            assertThat(payload.eventId()).isEqualTo(eventId);
            assertThat(payload.userId()).isEqualTo(userId);
            assertThat(payload.paymentTransId()).isEqualTo("iyz-pay-777");
            assertThat(payload.paymentItemTransId()).isEqualTo("iyz-item-888");
            assertThat(payload.refundAmount()).isEqualByComparingTo(new BigDecimal("425.50"));
            assertThat(payload.currency()).isEqualTo("TRY");
            assertThat(payload.reason()).isEqualTo("Schedule conflict");
        }

        @Test
        @DisplayName("Opsiyonel reason null olduğunda varsayılan 'USER_REQUESTED' gerekçesi ile Outbox yazılır")
        void initiateRefund_WhenRequestDtoIsNull_ShouldDefaultReasonToUserRequested() throws Exception {
            // GIVEN
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(completedTicket));
            given(eventRepository.findById(eventId)).willReturn(Optional.of(futurePublishedEvent));
            given(ticketMapper.toResponseDto(completedTicket))
                    .willReturn(TicketResponseDto.builder().id(ticketId).status(TicketStatus.REFUND_PENDING).build());

            // WHEN
            ticketService.initiateRefund(ticketId);

            // THEN
            ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
            verify(outboxEventRepository).save(outboxCaptor.capture());
            TicketRefundRequestedEventPayload payload = objectMapper.readValue(
                    outboxCaptor.getValue().getPayloadJson(), TicketRefundRequestedEventPayload.class);
            assertThat(payload.reason()).isEqualTo("USER_REQUESTED");
        }

        @ParameterizedTest
        @EnumSource(value = PayoutStatus.class, names = {"APPROVED", "FROZEN", "REFUNDED"})
        @DisplayName("PayoutStatus HELD değilse (APPROVED / FROZEN / REFUNDED) TICKET_PAYOUT_ALREADY_APPROVED (409) fırlatılır")
        void initiateRefund_WhenPayoutNotHeld_ShouldThrowTicketPayoutAlreadyApproved(PayoutStatus nonHeldStatus) {
            // GIVEN
            completedTicket.setPayoutStatus(nonHeldStatus);
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(completedTicket));

            // WHEN + THEN
            assertThatThrownBy(() -> ticketService.initiateRefund(ticketId, null))
                    .isInstanceOf(BaseException.class)
                    .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                            .isEqualTo(MessageType.TICKET_PAYOUT_ALREADY_APPROVED));

            assertThat(completedTicket.getStatus()).isEqualTo(TicketStatus.COMPLETED);
            verify(ticketRepository, never()).save(any());
            verify(outboxEventRepository, never()).save(any());
        }

        @ParameterizedTest
        @EnumSource(
                value = TicketStatus.class,
                names = {"PENDING", "USED", "REFUND_PENDING", "REFUNDED", "CANCELLED", "REFUND_FAILED"}
        )
        @DisplayName("COMPLETED dışındaki tüm bilet statüleri TICKET_NOT_ELIGIBLE_FOR_REFUND (409) ile reddedilir")
        void initiateRefund_WhenTicketStatusNotCompleted_ShouldThrowTicketNotEligibleForRefund(TicketStatus ineligibleStatus) {
            // GIVEN
            completedTicket.setStatus(ineligibleStatus);
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(completedTicket));

            // WHEN + THEN
            assertThatThrownBy(() -> ticketService.initiateRefund(ticketId, null))
                    .isInstanceOf(BaseException.class)
                    .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                            .isEqualTo(MessageType.TICKET_NOT_ELIGIBLE_FOR_REFUND));

            verify(ticketRepository, never()).save(any());
            verify(outboxEventRepository, never()).save(any());
        }

        @Test
        @DisplayName("PUBLISHED etkinlik zaten başlamışsa (date <= now) EVENT_NOT_ELIGIBLE_FOR_REFUND (409) fırlatılır")
        void initiateRefund_WhenPublishedEventAlreadyStarted_ShouldThrowEventNotEligibleForRefund() {
            // GIVEN
            futurePublishedEvent.setDate(LocalDateTime.now().minusMinutes(5));
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(completedTicket));
            given(eventRepository.findById(eventId)).willReturn(Optional.of(futurePublishedEvent));

            // WHEN + THEN
            assertThatThrownBy(() -> ticketService.initiateRefund(ticketId, null))
                    .isInstanceOf(BaseException.class)
                    .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                            .isEqualTo(MessageType.EVENT_NOT_ELIGIBLE_FOR_REFUND));

            assertThat(completedTicket.getStatus()).isEqualTo(TicketStatus.COMPLETED);
            verify(ticketRepository, never()).save(any());
            verify(outboxEventRepository, never()).save(any());
        }

        @Test
        @DisplayName("CANCELLED etkinlik tarihi geçmiş olsa dahi iade TALEBİNE İZİN VERİLİR")
        void initiateRefund_WhenCancelledEventInPast_ShouldAllowRefund() {
            // GIVEN
            Event pastCancelledEvent = Event.builder()
                    .userId(UUID.randomUUID())
                    .name("Cancelled Rock Show")
                    .venueName("Arena")
                    .venueAddress("Istanbul")
                    .date(LocalDateTime.now().minusDays(2))
                    .status(EventStatus.CANCELLED)
                    .build();
            pastCancelledEvent.setId(eventId);

            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(completedTicket));
            given(eventRepository.findById(eventId)).willReturn(Optional.of(pastCancelledEvent));
            given(ticketMapper.toResponseDto(completedTicket))
                    .willReturn(TicketResponseDto.builder().id(ticketId).status(TicketStatus.REFUND_PENDING).build());

            // WHEN
            TicketResponseDto result = ticketService.initiateRefund(ticketId, null);

            // THEN
            assertThat(result.getStatus()).isEqualTo(TicketStatus.REFUND_PENDING);
            assertThat(completedTicket.getStatus()).isEqualTo(TicketStatus.REFUND_PENDING);
            verify(ticketRepository).save(completedTicket);
            verify(outboxEventRepository).save(any(OutboxEvent.class));
        }

        @Test
        @DisplayName("SUSPENDED etkinlik tarihi geçmiş olsa dahi iade TALEBİNE İZİN VERİLİR")
        void initiateRefund_WhenSuspendedEventInPast_ShouldAllowRefund() {
            // GIVEN
            Event pastSuspendedEvent = Event.builder()
                    .userId(UUID.randomUUID())
                    .name("Suspended Festival")
                    .venueName("Park")
                    .venueAddress("Istanbul")
                    .date(LocalDateTime.now().minusHours(6))
                    .status(EventStatus.SUSPENDED)
                    .build();
            pastSuspendedEvent.setId(eventId);

            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(completedTicket));
            given(eventRepository.findById(eventId)).willReturn(Optional.of(pastSuspendedEvent));
            given(ticketMapper.toResponseDto(completedTicket))
                    .willReturn(TicketResponseDto.builder().id(ticketId).status(TicketStatus.REFUND_PENDING).build());

            // WHEN
            TicketResponseDto result = ticketService.initiateRefund(ticketId, null);

            // THEN
            assertThat(result.getStatus()).isEqualTo(TicketStatus.REFUND_PENDING);
            assertThat(completedTicket.getStatus()).isEqualTo(TicketStatus.REFUND_PENDING);
            verify(ticketRepository).save(completedTicket);
            verify(outboxEventRepository).save(any(OutboxEvent.class));
        }

        @ParameterizedTest
        @EnumSource(value = EventStatus.class, names = {"COMPLETED", "DRAFT"})
        @DisplayName("COMPLETED veya DRAFT statüsündeki etkinlikler için EVENT_NOT_ELIGIBLE_FOR_REFUND (409) fırlatılır")
        void initiateRefund_WhenEventIsCompletedOrDraft_ShouldThrowEventNotEligibleForRefund(EventStatus ineligibleEventStatus) {
            // GIVEN
            futurePublishedEvent.setStatus(ineligibleEventStatus);
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(completedTicket));
            given(eventRepository.findById(eventId)).willReturn(Optional.of(futurePublishedEvent));

            // WHEN + THEN
            assertThatThrownBy(() -> ticketService.initiateRefund(ticketId, null))
                    .isInstanceOf(BaseException.class)
                    .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                            .isEqualTo(MessageType.EVENT_NOT_ELIGIBLE_FOR_REFUND));

            verify(ticketRepository, never()).save(any());
            verify(outboxEventRepository, never()).save(any());
        }
    }

    // ─── RefundEventConsumer Tests ───────────────────────────────────────────────

    @Nested
    @DisplayName("RefundEventConsumer (Kafka Choreography, Idempotency & Error Classification)")
    class RefundEventConsumerTests {

        @Mock
        private KafkaConsumerIdempotencyService idempotencyService;

        @Mock
        private TransactionTemplate transactionTemplate;

        @Mock
        private PaymentService paymentService;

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
        private SeatLockService seatLockService;

        private RefundEventConsumer consumer;

        private String outboxEventId;
        private Ticket refundPendingTicket;
        private Seat soldSeat;
        private Event event;
        private User buyer;
        private String validPayloadJson;

        @BeforeEach
        void setUpConsumer() throws Exception {
            consumer = new RefundEventConsumer(
                    idempotencyService,
                    transactionTemplate,
                    paymentService,
                    ticketRepository,
                    seatRepository,
                    eventRepository,
                    userRepository,
                    outboxEventRepository,
                    seatLockService,
                    objectMapper
            );

            outboxEventId = UUID.randomUUID().toString();

            refundPendingTicket = Ticket.builder()
                    .userId(userId)
                    .seatId(seatId)
                    .eventId(eventId)
                    .purchasePrice(new BigDecimal("425.50"))
                    .paymentTransId("iyz-pay-777")
                    .paymentItemTransId("iyz-item-888")
                    .status(TicketStatus.REFUND_PENDING)
                    .payoutStatus(PayoutStatus.HELD)
                    .build();
            refundPendingTicket.setId(ticketId);

            soldSeat = Seat.builder()
                    .eventId(eventId)
                    .seatCode("B-07")
                    .price(new BigDecimal("425.50"))
                    .status(SeatStatus.SOLD)
                    .lockedBy(userId)
                    .lockExpiresAt(Instant.now().plusSeconds(60))
                    .build();
            soldSeat.setId(seatId);
            soldSeat.initSeatState();

            event = Event.builder()
                    .userId(UUID.randomUUID())
                    .name("Jazz Night 2026")
                    .venueName("Zorlu PSM")
                    .venueAddress("Istanbul")
                    .date(LocalDateTime.now().plusDays(10))
                    .status(EventStatus.PUBLISHED)
                    .build();
            event.setId(eventId);

            buyer = User.builder()
                    .email("buyer@example.com")
                    .role(Role.USER)
                    .build();
            buyer.setId(userId);

            TicketRefundRequestedEventPayload payload = new TicketRefundRequestedEventPayload(
                    ticketId,
                    seatId,
                    eventId,
                    userId,
                    "iyz-pay-777",
                    "iyz-item-888",
                    new BigDecimal("425.50"),
                    "TRY",
                    "User changed plans"
            );
            validPayloadJson = objectMapper.writeValueAsString(payload);
        }

        private void stubTransactionTemplateToRunImmediately() {
            doAnswer(inv -> {
                @SuppressWarnings("unchecked")
                Consumer<TransactionStatus> action = inv.getArgument(0);
                action.accept(mock(TransactionStatus.class));
                return null;
            }).when(transactionTemplate).executeWithoutResult(any());
        }

        @Test
        @DisplayName("Mutlu Yol: Redis kilidi -> TX dışı deterministik refund -> kısa TX (REFUNDED + seat AVAILABLE + TicketRefundedEvent) -> evictHoldKey -> DONE")
        void onTicketRefundRequested_HappyPath_ShouldRefundReleaseSeatWriteOutboxAndEvictHoldKey() throws Exception {
            // GIVEN
            given(idempotencyService.tryAcquireProcessing(RefundEventConsumer.CONSUMER_GROUP, outboxEventId))
                    .willReturn(true);
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(refundPendingTicket));
            given(paymentService.refund(any(PaymentRefundRequest.class))).willReturn(
                    new PaymentRefundResult("iyz-ref-101", "iyz-pay-777", new BigDecimal("425.50"), Instant.now())
            );
            stubTransactionTemplateToRunImmediately();
            given(seatRepository.findById(seatId)).willReturn(Optional.of(soldSeat));
            given(eventRepository.findById(eventId)).willReturn(Optional.of(event));
            given(userRepository.findById(userId)).willReturn(Optional.of(buyer));

            // WHEN
            consumer.onTicketRefundRequested(validPayloadJson, outboxEventId);

            // THEN: Çağrı sırası — harici refund TX dışında, ardından kısa TX, ardından evictHoldKey ve DONE
            ArgumentCaptor<PaymentRefundRequest> refundReqCaptor = ArgumentCaptor.forClass(PaymentRefundRequest.class);
            InOrder order = inOrder(idempotencyService, paymentService, transactionTemplate, seatLockService);
            order.verify(idempotencyService).tryAcquireProcessing(RefundEventConsumer.CONSUMER_GROUP, outboxEventId);
            order.verify(paymentService).refund(refundReqCaptor.capture());
            order.verify(transactionTemplate).executeWithoutResult(any());
            order.verify(seatLockService).evictHoldKey(seatId);
            order.verify(idempotencyService).markProcessed(RefundEventConsumer.CONSUMER_GROUP, outboxEventId);

            // Deterministik conversationId = "refund-" + ticketId
            PaymentRefundRequest capturedRefundReq = refundReqCaptor.getValue();
            assertThat(capturedRefundReq.conversationId()).isEqualTo("refund-" + ticketId);
            assertThat(capturedRefundReq.paymentTransId()).isEqualTo("iyz-pay-777");
            assertThat(capturedRefundReq.paymentItemTransId()).isEqualTo("iyz-item-888");
            assertThat(capturedRefundReq.amount()).isEqualByComparingTo(new BigDecimal("425.50"));
            assertThat(capturedRefundReq.currency()).isEqualTo("TRY");
            assertThat(capturedRefundReq.reason()).isEqualTo("User changed plans");

            // Bilet & hakediş durum geçişi
            assertThat(refundPendingTicket.getStatus()).isEqualTo(TicketStatus.REFUNDED);
            assertThat(refundPendingTicket.getPayoutStatus()).isEqualTo(PayoutStatus.REFUNDED);
            verify(ticketRepository).save(refundPendingTicket);

            // Koltuk State Pattern (SOLD -> AVAILABLE) ve kilit metadata temizliği
            assertThat(soldSeat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
            assertThat(soldSeat.getLockedBy()).isNull();
            assertThat(soldSeat.getLockExpiresAt()).isNull();
            verify(seatRepository).save(soldSeat);

            // Atomik TicketRefundedEvent Outbox kaydı
            ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
            verify(outboxEventRepository).save(outboxCaptor.capture());
            OutboxEvent savedOutbox = outboxCaptor.getValue();
            assertThat(savedOutbox.getAggregateType()).isEqualTo("TICKET");
            assertThat(savedOutbox.getAggregateId()).isEqualTo(ticketId);
            assertThat(savedOutbox.getEventType()).isEqualTo(OutboxEventType.TICKET_REFUNDED);
            assertThat(savedOutbox.getStatus()).isEqualTo(OutboxStatus.PENDING);

            TicketRefundedEventPayload refundedPayload = objectMapper.readValue(
                    savedOutbox.getPayloadJson(), TicketRefundedEventPayload.class);
            assertThat(refundedPayload.ticketId()).isEqualTo(ticketId);
            assertThat(refundedPayload.eventId()).isEqualTo(eventId);
            assertThat(refundedPayload.eventName()).isEqualTo("Jazz Night 2026");
            assertThat(refundedPayload.userEmail()).isEqualTo("buyer@example.com");
            assertThat(refundedPayload.refundAmount()).isEqualByComparingTo(new BigDecimal("425.50"));

            verify(idempotencyService, never()).releaseOnFailure(anyString(), anyString());
        }

        @Test
        @DisplayName("5xx / PaymentGatewayException: Kilit bırakılır, istisna Kafka retry/DLT için yeniden fırlatılır ve bilet REFUND_PENDING kalır")
        void onTicketRefundRequested_WhenPaymentGatewayException_ShouldReleaseLockAndRethrow() {
            // GIVEN
            given(idempotencyService.tryAcquireProcessing(RefundEventConsumer.CONSUMER_GROUP, outboxEventId))
                    .willReturn(true);
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(refundPendingTicket));
            PaymentGatewayException gatewayEx = new PaymentGatewayException("Iyzico HTTP 503 Service Unavailable");
            given(paymentService.refund(any(PaymentRefundRequest.class))).willThrow(gatewayEx);

            // WHEN + THEN
            assertThatThrownBy(() -> consumer.onTicketRefundRequested(validPayloadJson, outboxEventId))
                    .isSameAs(gatewayEx);

            assertThat(refundPendingTicket.getStatus()).isEqualTo(TicketStatus.REFUND_PENDING);
            verify(idempotencyService).releaseOnFailure(RefundEventConsumer.CONSUMER_GROUP, outboxEventId);
            verify(idempotencyService, never()).markProcessed(anyString(), anyString());
            verify(transactionTemplate, never()).executeWithoutResult(any());
            verify(seatLockService, never()).evictHoldKey(any());
        }

        @Test
        @DisplayName("5xx / BaseException(REFUND_GATEWAY_UNAVAILABLE): Kilit bırakılır ve istisna Kafka retry/DLT için yeniden fırlatılır")
        void onTicketRefundRequested_WhenRefundGatewayUnavailableBaseException_ShouldReleaseLockAndRethrow() {
            // GIVEN
            given(idempotencyService.tryAcquireProcessing(RefundEventConsumer.CONSUMER_GROUP, outboxEventId))
                    .willReturn(true);
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(refundPendingTicket));
            BaseException gatewayUnavailableEx = new BaseException(MessageType.REFUND_GATEWAY_UNAVAILABLE);
            given(paymentService.refund(any(PaymentRefundRequest.class))).willThrow(gatewayUnavailableEx);

            // WHEN + THEN
            assertThatThrownBy(() -> consumer.onTicketRefundRequested(validPayloadJson, outboxEventId))
                    .isSameAs(gatewayUnavailableEx);

            assertThat(refundPendingTicket.getStatus()).isEqualTo(TicketStatus.REFUND_PENDING);
            verify(idempotencyService).releaseOnFailure(RefundEventConsumer.CONSUMER_GROUP, outboxEventId);
            verify(idempotencyService, never()).markProcessed(anyString(), anyString());
            verify(transactionTemplate, never()).executeWithoutResult(any());
        }

        @Test
        @DisplayName("Retry 'already refunded' (PaymentRejectedException): REFUND_FAILED değil idempotent BAŞARI olarak kesinleştirilir")
        void onTicketRefundRequested_WhenPaymentRejectedWithAlreadyRefunded_ShouldTreatAsIdempotentSuccess() {
            // GIVEN
            given(idempotencyService.tryAcquireProcessing(RefundEventConsumer.CONSUMER_GROUP, outboxEventId))
                    .willReturn(true);
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(refundPendingTicket));
            given(paymentService.refund(any(PaymentRefundRequest.class)))
                    .willThrow(new PaymentRejectedException("5090", "Transaction has already been refunded"));
            stubTransactionTemplateToRunImmediately();
            given(seatRepository.findById(seatId)).willReturn(Optional.of(soldSeat));
            given(eventRepository.findById(eventId)).willReturn(Optional.of(event));
            given(userRepository.findById(userId)).willReturn(Optional.of(buyer));

            // WHEN
            consumer.onTicketRefundRequested(validPayloadJson, outboxEventId);

            // THEN: REFUND_FAILED değil REFUNDED + koltuk AVAILABLE + TicketRefundedEvent + DONE
            assertThat(refundPendingTicket.getStatus()).isEqualTo(TicketStatus.REFUNDED);
            assertThat(refundPendingTicket.getPayoutStatus()).isEqualTo(PayoutStatus.REFUNDED);
            assertThat(soldSeat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
            verify(outboxEventRepository).save(any(OutboxEvent.class));
            verify(seatLockService).evictHoldKey(seatId);
            verify(idempotencyService).markProcessed(RefundEventConsumer.CONSUMER_GROUP, outboxEventId);
            verify(idempotencyService, never()).releaseOnFailure(anyString(), anyString());
        }

        @Test
        @DisplayName("Retry 'already refunded' (BaseException PAYMENT_REJECTED): REFUND_FAILED değil idempotent BAŞARI olarak kesinleştirilir")
        void onTicketRefundRequested_WhenBaseExceptionPaymentRejectedAlreadyRefunded_ShouldTreatAsIdempotentSuccess() {
            // GIVEN
            given(idempotencyService.tryAcquireProcessing(RefundEventConsumer.CONSUMER_GROUP, outboxEventId))
                    .willReturn(true);
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(refundPendingTicket));
            given(paymentService.refund(any(PaymentRefundRequest.class)))
                    .willThrow(new BaseException(MessageType.PAYMENT_REJECTED, "Payment already refunded at provider"));
            stubTransactionTemplateToRunImmediately();
            given(seatRepository.findById(seatId)).willReturn(Optional.of(soldSeat));
            given(eventRepository.findById(eventId)).willReturn(Optional.of(event));
            given(userRepository.findById(userId)).willReturn(Optional.of(buyer));

            // WHEN
            consumer.onTicketRefundRequested(validPayloadJson, outboxEventId);

            // THEN
            assertThat(refundPendingTicket.getStatus()).isEqualTo(TicketStatus.REFUNDED);
            assertThat(refundPendingTicket.getPayoutStatus()).isEqualTo(PayoutStatus.REFUNDED);
            assertThat(soldSeat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
            verify(outboxEventRepository).save(any(OutboxEvent.class));
            verify(seatLockService).evictHoldKey(seatId);
            verify(idempotencyService).markProcessed(RefundEventConsumer.CONSUMER_GROUP, outboxEventId);
        }

        @Test
        @DisplayName("Gerçek 4xx (PaymentRejectedException): Bilet REFUND_FAILED yapılır, koltuk SOLD kalır, TicketRefundedEvent yazılmaz, Redis DONE olur")
        void onTicketRefundRequested_WhenRealPaymentRejectedException_ShouldMarkRefundFailedKeepSeatSoldAndMarkDone() {
            // GIVEN
            given(idempotencyService.tryAcquireProcessing(RefundEventConsumer.CONSUMER_GROUP, outboxEventId))
                    .willReturn(true);
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(refundPendingTicket));
            given(paymentService.refund(any(PaymentRefundRequest.class)))
                    .willThrow(new PaymentRejectedException("5001", "Invalid transaction"));
            stubTransactionTemplateToRunImmediately();

            // WHEN
            consumer.onTicketRefundRequested(validPayloadJson, outboxEventId);

            // THEN
            assertThat(refundPendingTicket.getStatus()).isEqualTo(TicketStatus.REFUND_FAILED);
            assertThat(refundPendingTicket.getPayoutStatus()).isEqualTo(PayoutStatus.HELD);
            assertThat(soldSeat.getStatus()).isEqualTo(SeatStatus.SOLD);

            verify(ticketRepository).save(refundPendingTicket);
            verify(seatRepository, never()).findById(any());
            verify(seatRepository, never()).save(any());
            verify(outboxEventRepository, never()).save(any());
            verify(seatLockService, never()).evictHoldKey(any());
            verify(idempotencyService).markProcessed(RefundEventConsumer.CONSUMER_GROUP, outboxEventId);
            verify(idempotencyService, never()).releaseOnFailure(anyString(), anyString());
        }

        @Test
        @DisplayName("Gerçek 4xx (BaseException PAYMENT_REJECTED): Bilet REFUND_FAILED yapılır, koltuk SOLD kalır, Redis DONE olur")
        void onTicketRefundRequested_WhenRealBaseExceptionPaymentRejected_ShouldMarkRefundFailedKeepSeatSoldAndMarkDone() {
            // GIVEN
            given(idempotencyService.tryAcquireProcessing(RefundEventConsumer.CONSUMER_GROUP, outboxEventId))
                    .willReturn(true);
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(refundPendingTicket));
            given(paymentService.refund(any(PaymentRefundRequest.class)))
                    .willThrow(new BaseException(MessageType.PAYMENT_REJECTED, "Invalid transaction"));
            stubTransactionTemplateToRunImmediately();

            // WHEN
            consumer.onTicketRefundRequested(validPayloadJson, outboxEventId);

            // THEN
            assertThat(refundPendingTicket.getStatus()).isEqualTo(TicketStatus.REFUND_FAILED);
            assertThat(soldSeat.getStatus()).isEqualTo(SeatStatus.SOLD);

            verify(ticketRepository).save(refundPendingTicket);
            verify(seatRepository, never()).save(any());
            verify(outboxEventRepository, never()).save(any());
            verify(seatLockService, never()).evictHoldKey(any());
            verify(idempotencyService).markProcessed(RefundEventConsumer.CONSUMER_GROUP, outboxEventId);
            verify(idempotencyService, never()).releaseOnFailure(anyString(), anyString());
        }

        @Test
        @DisplayName("Tekrarlanan mesaj (Redis tryAcquireProcessing = false): PaymentService çağrılmadan sessizce atlanır")
        void onTicketRefundRequested_WhenDuplicateMessageInRedis_ShouldSkipWithoutCallingPaymentService() {
            // GIVEN
            given(idempotencyService.tryAcquireProcessing(RefundEventConsumer.CONSUMER_GROUP, outboxEventId))
                    .willReturn(false);

            // WHEN
            consumer.onTicketRefundRequested(validPayloadJson, outboxEventId);

            // THEN
            verify(ticketRepository, never()).findById(any());
            verify(paymentService, never()).refund(any());
            verify(transactionTemplate, never()).executeWithoutResult(any());
            verify(idempotencyService, never()).markProcessed(anyString(), anyString());
        }

        @Test
        @DisplayName("DB-seviyesi idempotency: Bilet artık REFUND_PENDING değilse (örn. REFUNDED) PaymentService çağrılmaz ve DONE işaretlenir")
        void onTicketRefundRequested_WhenTicketAlreadyProcessedInDb_ShouldSkipIdempotentlyAndMarkDone() {
            // GIVEN
            refundPendingTicket.setStatus(TicketStatus.REFUNDED);
            given(idempotencyService.tryAcquireProcessing(RefundEventConsumer.CONSUMER_GROUP, outboxEventId))
                    .willReturn(true);
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(refundPendingTicket));

            // WHEN
            consumer.onTicketRefundRequested(validPayloadJson, outboxEventId);

            // THEN
            verify(paymentService, never()).refund(any());
            verify(transactionTemplate, never()).executeWithoutResult(any());
            verify(seatLockService, never()).evictHoldKey(any());
            verify(idempotencyService).markProcessed(RefundEventConsumer.CONSUMER_GROUP, outboxEventId);
        }

        @Test
        @DisplayName("Poison-Pill: Eksik X-Outbox-Event-Id başlığı NonRetryableKafkaMessageException fırlatır")
        void onTicketRefundRequested_WhenMissingOutboxEventIdHeader_ShouldThrowNonRetryable() {
            // WHEN + THEN
            assertThatThrownBy(() -> consumer.onTicketRefundRequested(validPayloadJson, "   "))
                    .isInstanceOf(NonRetryableKafkaMessageException.class);

            verify(idempotencyService, never()).tryAcquireProcessing(anyString(), anyString());
            verify(paymentService, never()).refund(any());
        }

        @Test
        @DisplayName("Poison-Pill: Bozuk JSON gövdesi kilidi bırakır ve NonRetryableKafkaMessageException fırlatır")
        void onTicketRefundRequested_WhenMalformedJsonPayload_ShouldReleaseLockAndThrowNonRetryable() {
            // GIVEN
            given(idempotencyService.tryAcquireProcessing(RefundEventConsumer.CONSUMER_GROUP, outboxEventId))
                    .willReturn(true);

            // WHEN + THEN
            assertThatThrownBy(() -> consumer.onTicketRefundRequested("{not-valid-json", outboxEventId))
                    .isInstanceOf(NonRetryableKafkaMessageException.class);

            verify(idempotencyService).releaseOnFailure(RefundEventConsumer.CONSUMER_GROUP, outboxEventId);
            verify(idempotencyService, never()).markProcessed(anyString(), anyString());
            verify(paymentService, never()).refund(any());
        }
    }
}
