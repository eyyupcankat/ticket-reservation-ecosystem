package com.eyyupcankat.ticketreservation.notification.kafka;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link KafkaEventProducerServiceImpl} için birim testleri.
 *
 * <p>Gerçek Kafka broker'ına ihtiyaç duymadan topic yönlendirme, partition key ataması,
 * UTF-8 izlenebilirlik/idempotency header'ları ve fail-secure hata senaryolarını doğrular.
 */
@ExtendWith(MockitoExtension.class)
class KafkaEventProducerServiceImplTest {

    private static final long SEND_TIMEOUT_SECONDS = 5L;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    private KafkaEventProducerServiceImpl producerService;

    @BeforeEach
    void setUp() {
        producerService = new KafkaEventProducerServiceImpl(kafkaTemplate, SEND_TIMEOUT_SECONDS);
    }

    @AfterEach
    void tearDown() {
        // InterruptedException testinin mevcut thread'in interrupt bayrağını kirletmemesini garanti eder.
        Thread.interrupted();
    }

    @Test
    @DisplayName("Geçerli OutboxEvent doğru topic, partition key ve UTF-8 header'lar ile senkron olarak yayınlanmalı")
    @SuppressWarnings("unchecked")
    void publish_shouldSendProducerRecordWithTopicPartitionKeyAndHeaders() {
        UUID eventId = UUID.randomUUID();
        UUID aggregateId = UUID.randomUUID();
        String payload = "{\"ticketId\":\"" + aggregateId + "\"}";

        OutboxEvent event = OutboxEvent.builder()
                .id(eventId)
                .aggregateType("TICKET")
                .aggregateId(aggregateId)
                .eventType(OutboxEventType.TICKET_PURCHASED)
                .payloadJson(payload)
                .build();

        SendResult<String, String> sendResult = mock(SendResult.class);
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(sendResult));

        producerService.publish(event);

        ArgumentCaptor<ProducerRecord<String, String>> recordCaptor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(recordCaptor.capture());

        ProducerRecord<String, String> captured = recordCaptor.getValue();
        assertThat(captured.topic()).isEqualTo("ticket-purchased");
        assertThat(captured.key()).isEqualTo(aggregateId.toString());
        assertThat(captured.value()).isEqualTo(payload);

        Header eventIdHeader = captured.headers().lastHeader(KafkaEventProducerService.HEADER_OUTBOX_EVENT_ID);
        Header eventTypeHeader = captured.headers().lastHeader(KafkaEventProducerService.HEADER_EVENT_TYPE);
        assertThat(eventIdHeader).isNotNull();
        assertThat(new String(eventIdHeader.value(), StandardCharsets.UTF_8)).isEqualTo(eventId.toString());
        assertThat(eventTypeHeader).isNotNull();
        assertThat(new String(eventTypeHeader.value(), StandardCharsets.UTF_8)).isEqualTo("TicketPurchasedEvent");
    }

    @Test
    @DisplayName("Null event verildiğinde fail-secure olarak UNKNOWN_OUTBOX_EVENT_TYPE fırlatılmalı")
    void publish_whenEventIsNull_shouldThrowUnknownOutboxEventType() {
        assertThatThrownBy(() -> producerService.publish(null))
                .isInstanceOf(BaseException.class)
                .extracting(ex -> ((BaseException) ex).getMessageType())
                .isEqualTo(MessageType.UNKNOWN_OUTBOX_EVENT_TYPE);

        verifyNoInteractions(kafkaTemplate);
    }

    @Test
    @DisplayName("EventType null olduğunda fail-secure olarak UNKNOWN_OUTBOX_EVENT_TYPE fırlatılmalı")
    void publish_whenEventTypeIsNull_shouldThrowUnknownOutboxEventType() {
        OutboxEvent event = OutboxEvent.builder()
                .id(UUID.randomUUID())
                .aggregateType("TICKET")
                .aggregateId(UUID.randomUUID())
                .eventType(null)
                .payloadJson("{}")
                .build();

        assertThatThrownBy(() -> producerService.publish(event))
                .isInstanceOf(BaseException.class)
                .extracting(ex -> ((BaseException) ex).getMessageType())
                .isEqualTo(MessageType.UNKNOWN_OUTBOX_EVENT_TYPE);

        verifyNoInteractions(kafkaTemplate);
    }

    @Test
    @DisplayName("Broker onayı zaman aşımına uğradığında KAFKA_PUBLISH_FAILED fırlatılmalı ve kök neden korunmalı")
    @SuppressWarnings("unchecked")
    void publish_whenBrokerAckTimesOut_shouldThrowKafkaPublishFailedWithCause() throws Exception {
        OutboxEvent event = sampleEvent(OutboxEventType.AUTH_OTP_REQUESTED);
        CompletableFuture<SendResult<String, String>> future = mock(CompletableFuture.class);
        TimeoutException timeoutException = new TimeoutException("broker timeout");
        when(future.get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS)).thenThrow(timeoutException);
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(future);

        assertThatThrownBy(() -> producerService.publish(event))
                .isInstanceOf(BaseException.class)
                .hasCause(timeoutException)
                .extracting(ex -> ((BaseException) ex).getMessageType())
                .isEqualTo(MessageType.KAFKA_PUBLISH_FAILED);
    }

    @Test
    @DisplayName("InterruptedException durumunda thread interrupt bayrağı geri yüklenmeli ve KAFKA_PUBLISH_FAILED fırlatılmalı")
    @SuppressWarnings("unchecked")
    void publish_whenInterrupted_shouldRestoreInterruptFlagAndThrowKafkaPublishFailed() throws Exception {
        OutboxEvent event = sampleEvent(OutboxEventType.TICKET_REFUNDED);
        CompletableFuture<SendResult<String, String>> future = mock(CompletableFuture.class);
        InterruptedException interruptedException = new InterruptedException("shutdown");
        when(future.get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS)).thenThrow(interruptedException);
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(future);

        assertThatThrownBy(() -> producerService.publish(event))
                .isInstanceOf(BaseException.class)
                .hasCause(interruptedException)
                .extracting(ex -> ((BaseException) ex).getMessageType())
                .isEqualTo(MessageType.KAFKA_PUBLISH_FAILED);

        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }

    @Test
    @DisplayName("ExecutionException durumunda kök broker hatası korunarak KAFKA_PUBLISH_FAILED fırlatılmalı")
    @SuppressWarnings("unchecked")
    void publish_whenExecutionFails_shouldThrowKafkaPublishFailedWithRootCause() throws Exception {
        OutboxEvent event = sampleEvent(OutboxEventType.PAYMENT_COMPENSATION_FAILED);
        CompletableFuture<SendResult<String, String>> future = mock(CompletableFuture.class);
        IllegalStateException rootCause = new IllegalStateException("broker disconnected");
        when(future.get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS)).thenThrow(new ExecutionException(rootCause));
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(future);

        assertThatThrownBy(() -> producerService.publish(event))
                .isInstanceOf(BaseException.class)
                .hasCause(rootCause)
                .extracting(ex -> ((BaseException) ex).getMessageType())
                .isEqualTo(MessageType.KAFKA_PUBLISH_FAILED);
    }

    @Test
    @DisplayName("KafkaTemplate senkron RuntimeException fırlattığında KAFKA_PUBLISH_FAILED olarak sarılmalı")
    @SuppressWarnings("unchecked")
    void publish_whenKafkaTemplateThrowsRuntimeException_shouldWrapInKafkaPublishFailed() {
        OutboxEvent event = sampleEvent(OutboxEventType.REFUND_SURGE_ALERT);
        RuntimeException runtimeException = new RuntimeException("serialization error");
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenThrow(runtimeException);

        assertThatThrownBy(() -> producerService.publish(event))
                .isInstanceOf(BaseException.class)
                .hasCause(runtimeException)
                .extracting(ex -> ((BaseException) ex).getMessageType())
                .isEqualTo(MessageType.KAFKA_PUBLISH_FAILED);
    }

    private OutboxEvent sampleEvent(OutboxEventType eventType) {
        return OutboxEvent.builder()
                .id(UUID.randomUUID())
                .aggregateType("TICKET")
                .aggregateId(UUID.randomUUID())
                .eventType(eventType)
                .payloadJson("{\"sample\":true}")
                .build();
    }
}
