package com.eyyupcankat.ticketreservation.notification.kafka;

import com.eyyupcankat.ticketreservation.common.config.JacksonConfig;
import com.eyyupcankat.ticketreservation.common.config.KafkaConfig;
import com.eyyupcankat.ticketreservation.notification.email.EmailSenderService;
import com.eyyupcankat.ticketreservation.notification.email.LoggingEmailSenderService;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.PaymentCompensationFailedEventPayload;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.TicketPurchasedEventPayload;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link NotificationConsumerService}, {@link DeadLetterConsumerService} ve
 * {@link RedissonKafkaConsumerIdempotencyService} bileşenlerinin {@code @EmbeddedKafka}
 * üzerinde uçtan uca entegrasyon testleri.
 *
 * <p><b>Test Mimarisi:</b>
 * <ul>
 *   <li><b>İzole Bağlam:</b> Yalnızca Kafka yapılandırması, Jackson, bildirim ve idempotency
 *       bean'leri yüklenir; PostgreSQL, MongoDB veya canlı Redis sunucusu gerektirmez.</li>
 *   <li><b>Bellek-İçi Redisson Simülasyonu:</b> {@link RedissonClient} bean'i thread-safe bir
 *       {@link ConcurrentHashMap} üzerinde çalışan sahte bir {@link RBucket} ile desteklenir;
 *       böylece iki aşamalı kilit ({@code PROCESSING} -> {@code DONE}), hata temizleme ve
 *       Redis kesintisi ({@code KAFKA_IDEMPOTENCY_UNAVAILABLE}) gerçekçi biçimde test edilir.</li>
 * </ul>
 */
@SpringBootTest(
        classes = {
                KafkaDlqIntegrationTest.InMemoryRedissonTestConfig.class,
                KafkaConfig.class,
                JacksonConfig.class,
                RedissonKafkaConsumerIdempotencyService.class,
                LoggingEmailSenderService.class,
                NotificationConsumerService.class,
                DeadLetterConsumerService.class
        },
        properties = {
                "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
                "spring.kafka.consumer.auto-offset-reset=earliest",
                "spring.kafka.consumer.key-deserializer=org.apache.kafka.common.serialization.StringDeserializer",
                "spring.kafka.consumer.value-deserializer=org.apache.kafka.common.serialization.StringDeserializer",
                "spring.kafka.producer.key-serializer=org.apache.kafka.common.serialization.StringSerializer",
                "spring.kafka.producer.value-serializer=org.apache.kafka.common.serialization.StringSerializer",
                "app.kafka.topic.partitions=1",
                "app.kafka.topic.replicas=1",
                "app.mail.enabled=false",
                "app.notification.admin-email=admin@ticketreservation.local"
        }
)
@ImportAutoConfiguration(KafkaAutoConfiguration.class)
@EmbeddedKafka(
        partitions = 1,
        topics = {
                "ticket-purchased", "ticket-purchased.DLT",
                "ticket-refund-requested", "ticket-refund-requested.DLT",
                "ticket-refunded", "ticket-refunded.DLT",
                "auth-otp-requested", "auth-otp-requested.DLT",
                "refund-surge-alert", "refund-surge-alert.DLT",
                "payment-compensation-failed", "payment-compensation-failed.DLT"
        }
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class KafkaDlqIntegrationTest {

    private static final String TOPIC_TICKET_PURCHASED = "ticket-purchased";
    private static final String TOPIC_TICKET_PURCHASED_DLT = "ticket-purchased.DLT";
    private static final String TOPIC_PAYMENT_COMPENSATION_FAILED = "payment-compensation-failed";

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ConcurrentHashMap<String, String> idempotencyStore;

    @Autowired
    private AtomicBoolean simulateRedisOutage;

    @MockitoSpyBean
    private KafkaConsumerIdempotencyService idempotencyService;

    @MockitoSpyBean
    private EmailSenderService emailSenderService;

    @MockitoSpyBean
    private DeadLetterConsumerService deadLetterConsumerService;

    @BeforeEach
    void setUp() {
        simulateRedisOutage.set(false);
        idempotencyStore.clear();
    }

    @Test
    @DisplayName("Senaryo A: Geçici hata 3 kez denenmeli, ardından ticket-purchased.DLT'ye düşmeli ve PROCESSING anahtarı temizlenmeli")
    void retryableFailure_shouldRetryThreeTimesRouteToDltAndReleaseIdempotencyKey() throws Exception {
        String eventId = UUID.randomUUID().toString();
        String targetEmail = "retry-" + eventId + "@example.com";
        TicketPurchasedEventPayload payload = new TicketPurchasedEventPayload(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "A-12", "Rock Fest", targetEmail, new BigDecimal("250.00"));

        doThrow(new RuntimeException("Simulated transient SMTP error"))
                .when(emailSenderService).sendEmail(eq(targetEmail), anyString(), anyString());

        sendRecord(TOPIC_TICKET_PURCHASED, eventId, objectMapper.writeValueAsString(payload), "TicketPurchasedEvent");

        // 1 ilk deneme + 2 retry = toplam 3 deneme
        verify(emailSenderService, timeout(15000).times(3))
                .sendEmail(eq(targetEmail), anyString(), anyString());

        verify(deadLetterConsumerService, timeout(15000).times(1))
                .consumeDeadLetter(eq(TOPIC_TICKET_PURCHASED_DLT), anyInt(), anyLong(), any(), eq(eventId), any(), any());

        verify(idempotencyService, times(3))
                .releaseOnFailure(NotificationConsumerService.CONSUMER_GROUP, eventId);

        assertThat(idempotencyStore)
                .doesNotContainKey("kafka:processed:" + NotificationConsumerService.CONSUMER_GROUP + ":" + eventId);
    }

    @Test
    @DisplayName("Senaryo B: Bozuk JSON veya eksik X-Outbox-Event-Id retry yapılmadan hemen DLT'ye yönlendirilmeli")
    void malformedJsonAndMissingHeader_shouldRouteImmediatelyToDltWithoutRetries() throws Exception {
        // 1) Bozuk JSON senaryosu
        String malformedEventId = UUID.randomUUID().toString();
        sendRecord(TOPIC_TICKET_PURCHASED, malformedEventId, "{invalid-json-payload", "TicketPurchasedEvent");

        verify(deadLetterConsumerService, timeout(15000).times(1))
                .consumeDeadLetter(eq(TOPIC_TICKET_PURCHASED_DLT), anyInt(), anyLong(), any(), eq(malformedEventId), any(), any());

        verify(idempotencyService, times(1))
                .tryAcquireProcessing(NotificationConsumerService.CONSUMER_GROUP, malformedEventId);
        verify(idempotencyService, times(1))
                .releaseOnFailure(NotificationConsumerService.CONSUMER_GROUP, malformedEventId);
        assertThat(idempotencyStore)
                .doesNotContainKey("kafka:processed:" + NotificationConsumerService.CONSUMER_GROUP + ":" + malformedEventId);

        // 2) Eksik X-Outbox-Event-Id başlığı senaryosu
        String noHeaderEmail = "noheader-" + UUID.randomUUID() + "@example.com";
        TicketPurchasedEventPayload validPayload = new TicketPurchasedEventPayload(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "B-01", "Jazz Night", noHeaderEmail, new BigDecimal("180.00"));
        ProducerRecord<String, String> recordWithoutHeader = new ProducerRecord<>(
                TOPIC_TICKET_PURCHASED, UUID.randomUUID().toString(), objectMapper.writeValueAsString(validPayload));
        kafkaTemplate.send(recordWithoutHeader).get();

        verify(deadLetterConsumerService, timeout(15000).times(1))
                .consumeDeadLetter(eq(TOPIC_TICKET_PURCHASED_DLT), anyInt(), anyLong(), any(), isNull(), any(), any());
        verify(emailSenderService, never()).sendEmail(eq(noHeaderEmail), anyString(), anyString());
    }

    @Test
    @DisplayName("Senaryo C: Aynı X-Outbox-Event-Id yalnızca 1 kez işlenmeli, farklı grup bloklanmamalı ve Redis kesintisi fail-secure olmalı")
    void twoPhaseIdempotency_shouldDeduplicateSameGroupNotBlockOtherGroupAndFailSecureOnRedisOutage() throws Exception {
        String dupEventId = UUID.randomUUID().toString();
        String dupEmail = "dup-" + dupEventId + "@example.com";
        TicketPurchasedEventPayload payload = new TicketPurchasedEventPayload(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "C-05", "Tech Conf", dupEmail, new BigDecimal("500.00"));
        String json = objectMapper.writeValueAsString(payload);

        // Aynı olay iki kez gönderilir
        sendRecord(TOPIC_TICKET_PURCHASED, dupEventId, json, "TicketPurchasedEvent");
        verify(emailSenderService, timeout(15000).times(1))
                .sendEmail(eq(dupEmail), anyString(), anyString());

        sendRecord(TOPIC_TICKET_PURCHASED, dupEventId, json, "TicketPurchasedEvent");
        verify(idempotencyService, timeout(15000).times(2))
                .tryAcquireProcessing(NotificationConsumerService.CONSUMER_GROUP, dupEventId);

        // E-posta yine yalnızca 1 kez gönderilmiş olmalıdır
        verify(emailSenderService, times(1))
                .sendEmail(eq(dupEmail), anyString(), anyString());
        assertThat(idempotencyStore.get("kafka:processed:" + NotificationConsumerService.CONSUMER_GROUP + ":" + dupEventId))
                .isEqualTo("DONE");

        // Farklı bir consumer group aynı eventId için bloklanmamalıdır
        assertThat(idempotencyService.tryAcquireProcessing("refund-consumer-group", dupEventId))
                .isTrue();

        // Redis kesintisi senaryosu: fail-secure olarak KAFKA_IDEMPOTENCY_UNAVAILABLE -> 3 deneme -> DLT
        String outageEventId = UUID.randomUUID().toString();
        simulateRedisOutage.set(true);
        sendRecord(TOPIC_TICKET_PURCHASED, outageEventId, json, "TicketPurchasedEvent");

        verify(idempotencyService, timeout(15000).times(3))
                .tryAcquireProcessing(NotificationConsumerService.CONSUMER_GROUP, outageEventId);
        verify(deadLetterConsumerService, timeout(15000).times(1))
                .consumeDeadLetter(eq(TOPIC_TICKET_PURCHASED_DLT), anyInt(), anyLong(), any(), eq(outageEventId), any(), any());
    }

    @Test
    @DisplayName("Senaryo D: payment-compensation-failed olayı tüketilip admin uyarısı tetiklenmeli")
    void paymentCompensationFailed_shouldTriggerAdminAlert() throws Exception {
        String eventId = UUID.randomUUID().toString();
        UUID ticketId = UUID.randomUUID();
        PaymentCompensationFailedEventPayload payload = new PaymentCompensationFailedEventPayload(
                ticketId, UUID.randomUUID(), UUID.randomUUID(), "pay-tx-999", "Iyzico refund timeout");

        sendRecord(TOPIC_PAYMENT_COMPENSATION_FAILED, eventId, objectMapper.writeValueAsString(payload),
                "PaymentCompensationFailedEvent");

        verify(emailSenderService, timeout(15000).times(1))
                .sendAdminAlert(contains(ticketId.toString()), contains("Iyzico refund timeout"));

        assertThat(idempotencyStore.get("kafka:processed:" + NotificationConsumerService.CONSUMER_GROUP + ":" + eventId))
                .isEqualTo("DONE");
    }

    private void sendRecord(String topic, String outboxEventId, String payload, String eventType) throws Exception {
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, outboxEventId, payload);
        record.headers().add(KafkaEventProducerService.HEADER_OUTBOX_EVENT_ID,
                outboxEventId.getBytes(StandardCharsets.UTF_8));
        record.headers().add(KafkaEventProducerService.HEADER_EVENT_TYPE,
                eventType.getBytes(StandardCharsets.UTF_8));
        kafkaTemplate.send(record).get();
    }

    /**
     * Canlı Redis gerektirmeden {@link RedissonClient} davranışını thread-safe bir
     * {@link ConcurrentHashMap} üzerinde simüle eden test yapılandırması.
     */
    @TestConfiguration
    static class InMemoryRedissonTestConfig {

        @Bean
        ConcurrentHashMap<String, String> idempotencyStore() {
            return new ConcurrentHashMap<>();
        }

        @Bean
        AtomicBoolean simulateRedisOutage() {
            return new AtomicBoolean(false);
        }

        @Bean
        @SuppressWarnings("unchecked")
        RedissonClient redissonClient(
                ConcurrentHashMap<String, String> idempotencyStore,
                AtomicBoolean simulateRedisOutage) {
            RedissonClient client = mock(RedissonClient.class);
            when(client.<String>getBucket(anyString(), eq(StringCodec.INSTANCE))).thenAnswer(inv -> {
                String key = inv.getArgument(0);
                RBucket<String> bucket = mock(RBucket.class);

                when(bucket.setIfAbsent(anyString(), any(Duration.class))).thenAnswer(call -> {
                    if (simulateRedisOutage.get()) {
                        throw new RedisException("Simulated Redis outage on setIfAbsent");
                    }
                    String value = call.getArgument(0);
                    return idempotencyStore.putIfAbsent(key, value) == null;
                });

                doAnswer(call -> {
                    if (simulateRedisOutage.get()) {
                        throw new RedisException("Simulated Redis outage on set");
                    }
                    String value = call.getArgument(0);
                    idempotencyStore.put(key, value);
                    return null;
                }).when(bucket).set(anyString(), any(Duration.class));

                when(bucket.delete()).thenAnswer(call -> {
                    if (simulateRedisOutage.get()) {
                        throw new RedisException("Simulated Redis outage on delete");
                    }
                    return idempotencyStore.remove(key) != null;
                });

                return bucket;
            });
            return client;
        }
    }
}
