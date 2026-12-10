package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.lock.DistributedLockService;
import com.eyyupcankat.ticketreservation.notification.kafka.KafkaEventProducerService;
import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxStatus;
import com.eyyupcankat.ticketreservation.ticket.repository.OutboxEventRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.client.RedisException;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * {@link OutboxPublisherService} için birim testleri (Unit Tests).
 *
 * <p><b>Test Kapsamı:</b>
 * <ul>
 *   <li>Happy path ({@code PENDING -> SENT}) ve öncelik sırası ({@code priority DESC}) korunumu.</li>
 *   <li>Hassas payload maskeleme ({@code AUTH_OTP_REQUESTED -> "[REDACTED]"}).</li>
 *   <li>Kayıt bazlı izolasyon (per-record isolation) ve üstel geri çekilme (exponential backoff).</li>
 *   <li>Maksimum yeniden deneme sınırında ({@code retryCount == 5}) {@code FAILED} durum geçişi.</li>
 *   <li>Fail-secure {@link BaseException} ve dağıtık lider kilidi / {@link RedisException} senaryoları.</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("OutboxPublisherService Unit Tests")
class OutboxPublisherServiceTest {

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private KafkaEventProducerService kafkaEventProducerService;

    @Mock
    private DistributedLockService distributedLockService;

    @Mock
    private TransactionTemplate transactionTemplate;

    @InjectMocks
    private OutboxPublisherService outboxPublisherService;

    /**
     * Mock {@link TransactionTemplate#executeWithoutResult(Consumer)} çağrısının verilen callback'i
     * doğrudan yürütmesini sağlayarak programatik transaction bloğunu birim testinde simüle eder.
     */
    @SuppressWarnings("unchecked")
    private void stubTransactionTemplate() {
        doAnswer(invocation -> {
            Consumer<TransactionStatus> callback = invocation.getArgument(0);
            callback.accept(mock(TransactionStatus.class));
            return null;
        }).when(transactionTemplate).executeWithoutResult(any(Consumer.class));
    }

    private OutboxEvent buildPendingEvent(OutboxEventType eventType, String payloadJson, int priority, int retryCount) {
        return OutboxEvent.builder()
                .id(UUID.randomUUID())
                .aggregateType("Ticket")
                .aggregateId(UUID.randomUUID())
                .eventType(eventType)
                .payloadJson(payloadJson)
                .status(OutboxStatus.PENDING)
                .priority(priority)
                .retryCount(retryCount)
                .nextRetryAt(retryCount > 0 ? Instant.now().minusSeconds(1) : null)
                .lastError(retryCount > 0 ? "Previous transient error" : null)
                .createdAt(Instant.now().minusSeconds(10))
                .build();
    }

    @Test
    @DisplayName("1) GIVEN ready PENDING events in priority DESC order WHEN publishPendingEvents runs THEN publishes in order and marks SENT")
    void publishPendingEvents_HappyPath_ShouldTransitionPendingToSentPreservingPriorityOrder() {
        stubTransactionTemplate();
        given(distributedLockService.tryLock(
                OutboxPublisherService.LOCK_KEY,
                OutboxPublisherService.WAIT_TIME_MS,
                OutboxPublisherService.LEASE_TIME_MS)).willReturn(true);

        OutboxEvent highPriorityEvent = buildPendingEvent(
                OutboxEventType.PAYMENT_COMPENSATION_FAILED, "{\"ticketId\":\"high\"}", 10, 0);
        OutboxEvent normalPriorityEvent = buildPendingEvent(
                OutboxEventType.TICKET_PURCHASED, "{\"ticketId\":\"normal\"}", 0, 0);

        given(outboxEventRepository.findReadyPendingEvents(
                eq(OutboxStatus.PENDING), any(Instant.class), eq(PageRequest.of(0, OutboxPublisherService.BATCH_SIZE))))
                .willReturn(List.of(highPriorityEvent, normalPriorityEvent));

        outboxPublisherService.publishPendingEvents();

        // Öncelik sırası (priority DESC) bozulmadan sırayla Kafka'ya yayınlanıp kaydedilmeli.
        InOrder inOrder = inOrder(kafkaEventProducerService, outboxEventRepository);
        inOrder.verify(kafkaEventProducerService).publish(highPriorityEvent);
        inOrder.verify(outboxEventRepository).save(highPriorityEvent);
        inOrder.verify(kafkaEventProducerService).publish(normalPriorityEvent);
        inOrder.verify(outboxEventRepository).save(normalPriorityEvent);

        assertThat(highPriorityEvent.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(highPriorityEvent.getProcessedAt()).isNotNull();
        assertThat(highPriorityEvent.getNextRetryAt()).isNull();
        assertThat(highPriorityEvent.getLastError()).isNull();

        assertThat(normalPriorityEvent.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(normalPriorityEvent.getProcessedAt()).isNotNull();
        assertThat(normalPriorityEvent.getNextRetryAt()).isNull();
        assertThat(normalPriorityEvent.getLastError()).isNull();

        verify(distributedLockService).unlock(OutboxPublisherService.LOCK_KEY);
    }

    @Test
    @DisplayName("2) GIVEN sensitive AUTH_OTP_REQUESTED and non-sensitive TICKET_PURCHASED events WHEN published THEN only sensitive payload is redacted")
    void publishPendingEvents_ShouldRedactSensitivePayloadAndKeepNonSensitiveIntact() {
        stubTransactionTemplate();
        given(distributedLockService.tryLock(
                OutboxPublisherService.LOCK_KEY,
                OutboxPublisherService.WAIT_TIME_MS,
                OutboxPublisherService.LEASE_TIME_MS)).willReturn(true);

        String originalTicketPayload = "{\"ticketId\":\"t-123\",\"seat\":\"A1\"}";
        OutboxEvent otpEvent = buildPendingEvent(
                OutboxEventType.AUTH_OTP_REQUESTED, "{\"email\":\"user@test.com\",\"otp\":\"482910\"}", 5, 0);
        OutboxEvent ticketEvent = buildPendingEvent(
                OutboxEventType.TICKET_PURCHASED, originalTicketPayload, 0, 0);

        given(outboxEventRepository.findReadyPendingEvents(
                eq(OutboxStatus.PENDING), any(Instant.class), eq(PageRequest.of(0, OutboxPublisherService.BATCH_SIZE))))
                .willReturn(List.of(otpEvent, ticketEvent));

        outboxPublisherService.publishPendingEvents();

        assertThat(otpEvent.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(otpEvent.getPayloadJson()).isEqualTo(OutboxPublisherService.REDACTED_PAYLOAD);

        assertThat(ticketEvent.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(ticketEvent.getPayloadJson()).isEqualTo(originalTicketPayload);

        verify(outboxEventRepository).save(otpEvent);
        verify(outboxEventRepository).save(ticketEvent);
        verify(distributedLockService).unlock(OutboxPublisherService.LOCK_KEY);
    }

    @Test
    @DisplayName("3) GIVEN failure on 1st event WHEN publishPendingEvents runs THEN isolates failure and still publishes 2nd event as SENT")
    void publishPendingEvents_WhenFirstEventFails_ShouldIsolateAndStillPublishSecondEvent() {
        stubTransactionTemplate();
        given(distributedLockService.tryLock(
                OutboxPublisherService.LOCK_KEY,
                OutboxPublisherService.WAIT_TIME_MS,
                OutboxPublisherService.LEASE_TIME_MS)).willReturn(true);

        OutboxEvent failingEvent = buildPendingEvent(
                OutboxEventType.TICKET_PURCHASED, "{\"ticketId\":\"fail-1\"}", 0, 0);
        OutboxEvent succeedingEvent = buildPendingEvent(
                OutboxEventType.TICKET_REFUNDED, "{\"ticketId\":\"ok-2\"}", 0, 0);

        given(outboxEventRepository.findReadyPendingEvents(
                eq(OutboxStatus.PENDING), any(Instant.class), eq(PageRequest.of(0, OutboxPublisherService.BATCH_SIZE))))
                .willReturn(List.of(failingEvent, succeedingEvent));

        doThrow(new BaseException(MessageType.KAFKA_PUBLISH_FAILED, failingEvent.getId(), "ticket-purchased", "Broker timeout"))
                .when(kafkaEventProducerService).publish(failingEvent);
        doNothing().when(kafkaEventProducerService).publish(succeedingEvent);

        outboxPublisherService.publishPendingEvents();

        // 1. kayıt PENDING kalıp retryCount=1 ve nextRetryAt ayarlanmalı.
        assertThat(failingEvent.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(failingEvent.getRetryCount()).isEqualTo(1);
        assertThat(failingEvent.getNextRetryAt()).isNotNull();
        assertThat(failingEvent.getLastError()).contains("Broker timeout");
        assertThat(failingEvent.getProcessedAt()).isNull();

        // 2. kayıt 1. kayıttaki hatadan etkilenmeden SENT olmalı.
        assertThat(succeedingEvent.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(succeedingEvent.getProcessedAt()).isNotNull();
        assertThat(succeedingEvent.getNextRetryAt()).isNull();
        assertThat(succeedingEvent.getLastError()).isNull();

        verify(outboxEventRepository).save(failingEvent);
        verify(outboxEventRepository).save(succeedingEvent);
        verify(distributedLockService).unlock(OutboxPublisherService.LOCK_KEY);
    }

    @ParameterizedTest(name = "initialRetry={0} -> newRetry={1}, backoff={2}s")
    @CsvSource({
            "0, 1, 5",
            "1, 2, 15",
            "2, 3, 45",
            "3, 4, 120"
    })
    @DisplayName("4) GIVEN transient publish failure WHEN retryCount < 5 THEN applies exponential backoff and keeps PENDING")
    void publishPendingEvents_OnTransientFailure_ShouldApplyExponentialBackoff(
            int initialRetryCount, int expectedNewRetryCount, long expectedBackoffSeconds) {
        stubTransactionTemplate();
        given(distributedLockService.tryLock(
                OutboxPublisherService.LOCK_KEY,
                OutboxPublisherService.WAIT_TIME_MS,
                OutboxPublisherService.LEASE_TIME_MS)).willReturn(true);

        OutboxEvent event = buildPendingEvent(
                OutboxEventType.TICKET_PURCHASED, "{\"ticketId\":\"retry-test\"}", 0, initialRetryCount);

        given(outboxEventRepository.findReadyPendingEvents(
                eq(OutboxStatus.PENDING), any(Instant.class), eq(PageRequest.of(0, OutboxPublisherService.BATCH_SIZE))))
                .willReturn(List.of(event));

        doThrow(new RuntimeException("Transient Kafka broker error"))
                .when(kafkaEventProducerService).publish(event);

        Instant before = Instant.now();
        outboxPublisherService.publishPendingEvents();
        Instant after = Instant.now();

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(event.getRetryCount()).isEqualTo(expectedNewRetryCount);
        assertThat(event.getLastError()).isEqualTo("Transient Kafka broker error");
        assertThat(event.getNextRetryAt())
                .isNotNull()
                .isBetween(before.plusSeconds(expectedBackoffSeconds), after.plusSeconds(expectedBackoffSeconds));

        verify(outboxEventRepository).save(event);
        verify(distributedLockService).unlock(OutboxPublisherService.LOCK_KEY);
    }

    @Test
    @DisplayName("5) GIVEN 5th consecutive failure (retryCount 4 -> 5) WHEN publish fails THEN transitions to FAILED and clears nextRetryAt")
    void publishPendingEvents_OnFifthFailure_ShouldTransitionToFailedAndClearNextRetryAt() {
        stubTransactionTemplate();
        given(distributedLockService.tryLock(
                OutboxPublisherService.LOCK_KEY,
                OutboxPublisherService.WAIT_TIME_MS,
                OutboxPublisherService.LEASE_TIME_MS)).willReturn(true);

        OutboxEvent event = buildPendingEvent(
                OutboxEventType.TICKET_REFUND_REQUESTED, "{\"ticketId\":\"max-retry\"}", 0, 4);

        given(outboxEventRepository.findReadyPendingEvents(
                eq(OutboxStatus.PENDING), any(Instant.class), eq(PageRequest.of(0, OutboxPublisherService.BATCH_SIZE))))
                .willReturn(List.of(event));

        doThrow(new BaseException(MessageType.KAFKA_PUBLISH_FAILED, event.getId(), "ticket-refund-requested", "Cluster down"))
                .when(kafkaEventProducerService).publish(event);

        outboxPublisherService.publishPendingEvents();

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.FAILED);
        assertThat(event.getRetryCount()).isEqualTo(OutboxPublisherService.MAX_RETRIES);
        assertThat(event.getNextRetryAt()).isNull();
        assertThat(event.getLastError()).contains("Cluster down");

        verify(outboxEventRepository).save(event);
        verify(distributedLockService).unlock(OutboxPublisherService.LOCK_KEY);
    }

    @Test
    @DisplayName("6) GIVEN publish throws BaseException(UNKNOWN_OUTBOX_EVENT_TYPE) WHEN publishPendingEvents runs THEN fails securely without crashing scheduler")
    void publishPendingEvents_WhenUnknownEventTypeException_ShouldHandleFailSecurely() {
        stubTransactionTemplate();
        given(distributedLockService.tryLock(
                OutboxPublisherService.LOCK_KEY,
                OutboxPublisherService.WAIT_TIME_MS,
                OutboxPublisherService.LEASE_TIME_MS)).willReturn(true);

        OutboxEvent event = buildPendingEvent(null, "{\"legacy\":true}", 0, 0);

        given(outboxEventRepository.findReadyPendingEvents(
                eq(OutboxStatus.PENDING), any(Instant.class), eq(PageRequest.of(0, OutboxPublisherService.BATCH_SIZE))))
                .willReturn(List.of(event));

        doThrow(new BaseException(MessageType.UNKNOWN_OUTBOX_EVENT_TYPE, "null"))
                .when(kafkaEventProducerService).publish(event);

        assertThatCode(() -> outboxPublisherService.publishPendingEvents()).doesNotThrowAnyException();

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(event.getRetryCount()).isEqualTo(1);
        assertThat(event.getNextRetryAt()).isNotNull();
        assertThat(event.getLastError()).contains("Unknown or unsupported outbox event type");

        verify(outboxEventRepository).save(event);
        verify(distributedLockService).unlock(OutboxPublisherService.LOCK_KEY);
    }

    @Test
    @DisplayName("7) GIVEN leader lock NOT acquired WHEN publishPendingEvents runs THEN skips polling and never invokes repository or producer")
    void publishPendingEvents_WhenLeaderLockNotAcquired_ShouldSkipPolling() {
        given(distributedLockService.tryLock(
                OutboxPublisherService.LOCK_KEY,
                OutboxPublisherService.WAIT_TIME_MS,
                OutboxPublisherService.LEASE_TIME_MS)).willReturn(false);

        outboxPublisherService.publishPendingEvents();

        verify(outboxEventRepository, never()).findReadyPendingEvents(any(), any(), any());
        verify(kafkaEventProducerService, never()).publish(any());
        verify(distributedLockService, never()).unlock(anyString());
    }

    @Test
    @DisplayName("8) GIVEN RedisException while acquiring leader lock WHEN publishPendingEvents runs THEN handles cleanly without propagating")
    void publishPendingEvents_WhenRedisExceptionOnTryLock_ShouldHandleCleanly() {
        given(distributedLockService.tryLock(
                OutboxPublisherService.LOCK_KEY,
                OutboxPublisherService.WAIT_TIME_MS,
                OutboxPublisherService.LEASE_TIME_MS)).willThrow(new RedisException("Redis cluster unreachable"));

        assertThatCode(() -> outboxPublisherService.publishPendingEvents()).doesNotThrowAnyException();

        verify(outboxEventRepository, never()).findReadyPendingEvents(any(), any(), any());
        verify(kafkaEventProducerService, never()).publish(any());
        verify(distributedLockService, never()).unlock(anyString());
    }
}
