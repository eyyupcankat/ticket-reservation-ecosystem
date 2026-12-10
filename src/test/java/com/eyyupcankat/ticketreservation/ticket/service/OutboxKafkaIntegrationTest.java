package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.lock.DistributedLockService;
import com.eyyupcankat.ticketreservation.notification.kafka.KafkaEventProducerService;
import com.eyyupcankat.ticketreservation.notification.kafka.KafkaEventProducerServiceImpl;
import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxStatus;
import com.eyyupcankat.ticketreservation.ticket.repository.OutboxEventRepository;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * {@link OutboxPublisherService} ile gerçek {@link KafkaEventProducerServiceImpl} bileşenlerinin
 * gömülü Apache Kafka ({@link EmbeddedKafka}) broker'ı üzerinden uçtan uca entegrasyonunu doğrular.
 *
 * <p><b>Mimari İzolasyon Kararı:</b>
 * Harici PostgreSQL, Redis veya MongoDB konteynerlerine bağımlı olmamak için yalnızca Kafka producer
 * altyapısı, {@link KafkaEventProducerServiceImpl} ve {@link OutboxPublisherService} minimal bir
 * Spring test bağlamında ({@link SpringJUnitConfig}) ayağa kaldırılır; repository, distributed lock
 * ve {@link TransactionTemplate} bağımlılıkları {@link MockitoBean} ile soyutlanır.
 */
@SpringJUnitConfig(classes = {
        OutboxKafkaIntegrationTest.EmbeddedKafkaTestConfig.class,
        KafkaEventProducerServiceImpl.class,
        OutboxPublisherService.class
})
@EmbeddedKafka(partitions = 3, topics = {"ticket-purchased", "auth-otp-requested"})
@TestPropertySource(properties = {"app.outbox.send-timeout-seconds=5"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("Outbox -> Kafka Embedded Integration Tests")
class OutboxKafkaIntegrationTest {

    /**
     * Gömülü Kafka broker'ına bağlanan gerçek {@link KafkaTemplate} bean'ini üreten
     * minimal test konfigürasyonu. Üretimdeki {@code acks=all}, {@code enable.idempotence=true}
     * ve {@code retries=3} güvenilirlik ayarlarını birebir yansıtır.
     */
    @Configuration
    static class EmbeddedKafkaTestConfig {

        @Bean
        ProducerFactory<String, String> producerFactory(EmbeddedKafkaBroker embeddedKafkaBroker) {
            Map<String, Object> props = new HashMap<>();
            props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, embeddedKafkaBroker.getBrokersAsString());
            props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
            props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
            props.put(ProducerConfig.ACKS_CONFIG, "all");
            props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
            props.put(ProducerConfig.RETRIES_CONFIG, 3);
            return new DefaultKafkaProducerFactory<>(props);
        }

        @Bean
        KafkaTemplate<String, String> kafkaTemplate(ProducerFactory<String, String> producerFactory) {
            return new KafkaTemplate<>(producerFactory);
        }
    }

    @Autowired
    private OutboxPublisherService outboxPublisherService;

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    @MockitoBean
    private OutboxEventRepository outboxEventRepository;

    @MockitoBean
    private DistributedLockService distributedLockService;

    @MockitoBean
    private TransactionTemplate transactionTemplate;

    @SuppressWarnings("unchecked")
    private void stubTransactionTemplate() {
        doAnswer(invocation -> {
            java.util.function.Consumer<TransactionStatus> callback = invocation.getArgument(0);
            callback.accept(mock(TransactionStatus.class));
            return null;
        }).when(transactionTemplate).executeWithoutResult(any(java.util.function.Consumer.class));
    }

    private Consumer<String, String> createTestConsumer(String groupId, String topic) {
        Map<String, Object> consumerProps = new HashMap<>();
        consumerProps.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, embeddedKafkaBroker.getBrokersAsString());
        consumerProps.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        consumerProps.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProps.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);

        Consumer<String, String> consumer = new DefaultKafkaConsumerFactory<String, String>(consumerProps).createConsumer();
        embeddedKafkaBroker.consumeFromAnEmbeddedTopic(consumer, topic);
        return consumer;
    }

    private String readHeaderAsUtf8(ConsumerRecord<String, String> record, String headerName) {
        Header header = record.headers().lastHeader(headerName);
        assertThat(header)
                .as("Expected Kafka header '%s' to be present", headerName)
                .isNotNull();
        return new String(header.value(), StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("GIVEN PENDING TICKET_PURCHASED event WHEN publishPendingEvents runs THEN publishes to 'ticket-purchased' with exact key, payload, and headers")
    void publishPendingEvents_ShouldPublishTicketPurchasedEventToEmbeddedKafka() {
        stubTransactionTemplate();
        given(distributedLockService.tryLock(
                OutboxPublisherService.LOCK_KEY,
                OutboxPublisherService.WAIT_TIME_MS,
                OutboxPublisherService.LEASE_TIME_MS)).willReturn(true);

        UUID eventId = UUID.randomUUID();
        UUID aggregateId = UUID.randomUUID();
        String payloadJson = "{\"ticketId\":\"" + aggregateId + "\",\"price\":250.00}";

        OutboxEvent event = OutboxEvent.builder()
                .id(eventId)
                .aggregateType("Ticket")
                .aggregateId(aggregateId)
                .eventType(OutboxEventType.TICKET_PURCHASED)
                .payloadJson(payloadJson)
                .status(OutboxStatus.PENDING)
                .priority(0)
                .retryCount(0)
                .createdAt(Instant.now())
                .build();

        given(outboxEventRepository.findReadyPendingEvents(
                eq(OutboxStatus.PENDING), any(Instant.class), eq(PageRequest.of(0, OutboxPublisherService.BATCH_SIZE))))
                .willReturn(List.of(event));

        outboxPublisherService.publishPendingEvents();

        try (Consumer<String, String> consumer = createTestConsumer("ticket-purchased-it-group", "ticket-purchased")) {
            ConsumerRecord<String, String> record = KafkaTestUtils.getSingleRecord(
                    consumer, "ticket-purchased", Duration.ofSeconds(10));

            assertThat(record.topic()).isEqualTo("ticket-purchased");
            assertThat(record.key()).isEqualTo(aggregateId.toString());
            assertThat(record.value()).isEqualTo(payloadJson);
            assertThat(readHeaderAsUtf8(record, KafkaEventProducerService.HEADER_OUTBOX_EVENT_ID))
                    .isEqualTo(eventId.toString());
            assertThat(readHeaderAsUtf8(record, KafkaEventProducerService.HEADER_EVENT_TYPE))
                    .isEqualTo("TicketPurchasedEvent");
        }

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(event.getProcessedAt()).isNotNull();
        assertThat(event.getPayloadJson()).isEqualTo(payloadJson);
        verify(outboxEventRepository).save(event);
        verify(distributedLockService).unlock(OutboxPublisherService.LOCK_KEY);
    }

    @Test
    @DisplayName("GIVEN sensitive AUTH_OTP_REQUESTED event WHEN publishPendingEvents runs THEN delivers original payload to Kafka and redacts DB entity afterwards")
    void publishPendingEvents_WhenSensitiveOtpEvent_ShouldDeliverOriginalPayloadAndRedactAfterSent() {
        stubTransactionTemplate();
        given(distributedLockService.tryLock(
                OutboxPublisherService.LOCK_KEY,
                OutboxPublisherService.WAIT_TIME_MS,
                OutboxPublisherService.LEASE_TIME_MS)).willReturn(true);

        UUID eventId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        String sensitivePayload = "{\"userId\":\"" + userId + "\",\"otp\":\"918273\"}";

        OutboxEvent otpEvent = OutboxEvent.builder()
                .id(eventId)
                .aggregateType("User")
                .aggregateId(userId)
                .eventType(OutboxEventType.AUTH_OTP_REQUESTED)
                .payloadJson(sensitivePayload)
                .status(OutboxStatus.PENDING)
                .priority(10)
                .retryCount(0)
                .createdAt(Instant.now())
                .build();

        given(outboxEventRepository.findReadyPendingEvents(
                eq(OutboxStatus.PENDING), any(Instant.class), eq(PageRequest.of(0, OutboxPublisherService.BATCH_SIZE))))
                .willReturn(List.of(otpEvent));

        outboxPublisherService.publishPendingEvents();

        try (Consumer<String, String> consumer = createTestConsumer("auth-otp-it-group", "auth-otp-requested")) {
            ConsumerRecord<String, String> record = KafkaTestUtils.getSingleRecord(
                    consumer, "auth-otp-requested", Duration.ofSeconds(10));

            // Kafka broker'a ham OTP yükü eksiksiz ulaşmalı; maskeleme yalnızca gönderim sonrası DB'de yapılmalı.
            assertThat(record.topic()).isEqualTo("auth-otp-requested");
            assertThat(record.key()).isEqualTo(userId.toString());
            assertThat(record.value()).isEqualTo(sensitivePayload);
            assertThat(readHeaderAsUtf8(record, KafkaEventProducerService.HEADER_OUTBOX_EVENT_ID))
                    .isEqualTo(eventId.toString());
            assertThat(readHeaderAsUtf8(record, KafkaEventProducerService.HEADER_EVENT_TYPE))
                    .isEqualTo("AuthOtpRequestedEvent");
        }

        assertThat(otpEvent.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(otpEvent.getProcessedAt()).isNotNull();
        assertThat(otpEvent.getPayloadJson()).isEqualTo(OutboxPublisherService.REDACTED_PAYLOAD);
        verify(outboxEventRepository).save(otpEvent);
        verify(distributedLockService).unlock(OutboxPublisherService.LOCK_KEY);
    }
}
