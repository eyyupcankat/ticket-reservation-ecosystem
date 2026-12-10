package com.eyyupcankat.ticketreservation.notification.kafka;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.redisson.client.codec.StringCodec;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link RedissonKafkaConsumerIdempotencyService} için birim testleri.
 *
 * <p>İki aşamalı Redis idempotency kilidi ({@code PROCESSING} 60sn TTL -> {@code DONE} 24sa TTL),
 * hata anında kilidin serbest bırakılması ({@code releaseOnFailure}) ve Redis kesintilerinde
 * fail-secure olarak {@link MessageType#KAFKA_IDEMPOTENCY_UNAVAILABLE} fırlatılmasını doğrular.
 */
@ExtendWith(MockitoExtension.class)
class RedissonKafkaConsumerIdempotencyServiceTest {

    private static final String CONSUMER_GROUP = "notification-consumer-group";
    private static final String OUTBOX_EVENT_ID = "11111111-2222-3333-4444-555555555555";
    private static final String EXPECTED_KEY = "kafka:processed:" + CONSUMER_GROUP + ":" + OUTBOX_EVENT_ID;

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RBucket<String> bucket;

    private RedissonKafkaConsumerIdempotencyService idempotencyService;

    @BeforeEach
    void setUp() {
        idempotencyService = new RedissonKafkaConsumerIdempotencyService(redissonClient);
    }

    @Test
    @DisplayName("tryAcquireProcessing: anahtar yoksa 60 saniye TTL ile PROCESSING yazıp true dönmeli")
    void tryAcquireProcessing_whenKeyAbsent_shouldSetProcessingWith60sTtlAndReturnTrue() {
        when(redissonClient.<String>getBucket(EXPECTED_KEY, StringCodec.INSTANCE)).thenReturn(bucket);
        when(bucket.setIfAbsent("PROCESSING", Duration.ofSeconds(60))).thenReturn(true);

        boolean acquired = idempotencyService.tryAcquireProcessing(CONSUMER_GROUP, OUTBOX_EVENT_ID);

        assertThat(acquired).isTrue();
        verify(bucket).setIfAbsent("PROCESSING", Duration.ofSeconds(60));
    }

    @Test
    @DisplayName("tryAcquireProcessing: anahtar zaten varsa false dönmeli")
    void tryAcquireProcessing_whenKeyAlreadyPresent_shouldReturnFalse() {
        when(redissonClient.<String>getBucket(EXPECTED_KEY, StringCodec.INSTANCE)).thenReturn(bucket);
        when(bucket.setIfAbsent("PROCESSING", Duration.ofSeconds(60))).thenReturn(false);

        boolean acquired = idempotencyService.tryAcquireProcessing(CONSUMER_GROUP, OUTBOX_EVENT_ID);

        assertThat(acquired).isFalse();
        verify(bucket).setIfAbsent("PROCESSING", Duration.ofSeconds(60));
    }

    @Test
    @DisplayName("markProcessed: 24 saat TTL ile DONE durumunu yazmalı")
    void markProcessed_shouldSetDoneWith24hTtl() {
        when(redissonClient.<String>getBucket(EXPECTED_KEY, StringCodec.INSTANCE)).thenReturn(bucket);

        idempotencyService.markProcessed(CONSUMER_GROUP, OUTBOX_EVENT_ID);

        verify(bucket).set("DONE", Duration.ofHours(24));
    }

    @Test
    @DisplayName("releaseOnFailure: yeniden denemeye izin vermek için Redis anahtarını silmeli")
    void releaseOnFailure_shouldDeleteKey() {
        when(redissonClient.<String>getBucket(EXPECTED_KEY, StringCodec.INSTANCE)).thenReturn(bucket);

        idempotencyService.releaseOnFailure(CONSUMER_GROUP, OUTBOX_EVENT_ID);

        verify(bucket).delete();
    }

    @Test
    @DisplayName("tryAcquireProcessing: Redis hatasında fail-secure olarak KAFKA_IDEMPOTENCY_UNAVAILABLE fırlatmalı")
    void tryAcquireProcessing_whenRedisFails_shouldThrowKafkaIdempotencyUnavailable() {
        RedisException redisException = new RedisException("Redis connection refused");
        when(redissonClient.<String>getBucket(anyString(), eq(StringCodec.INSTANCE))).thenReturn(bucket);
        when(bucket.setIfAbsent(anyString(), any(Duration.class))).thenThrow(redisException);

        assertThatThrownBy(() -> idempotencyService.tryAcquireProcessing(CONSUMER_GROUP, OUTBOX_EVENT_ID))
                .isInstanceOf(BaseException.class)
                .hasCause(redisException)
                .extracting(ex -> ((BaseException) ex).getMessageType())
                .isEqualTo(MessageType.KAFKA_IDEMPOTENCY_UNAVAILABLE);
    }

    @Test
    @DisplayName("markProcessed: Redis hatasında fail-secure olarak KAFKA_IDEMPOTENCY_UNAVAILABLE fırlatmalı")
    void markProcessed_whenRedisFails_shouldThrowKafkaIdempotencyUnavailable() {
        RedisException redisException = new RedisException("Redis write timeout");
        when(redissonClient.<String>getBucket(anyString(), eq(StringCodec.INSTANCE))).thenReturn(bucket);
        doThrow(redisException).when(bucket).set(anyString(), any(Duration.class));

        assertThatThrownBy(() -> idempotencyService.markProcessed(CONSUMER_GROUP, OUTBOX_EVENT_ID))
                .isInstanceOf(BaseException.class)
                .hasCause(redisException)
                .extracting(ex -> ((BaseException) ex).getMessageType())
                .isEqualTo(MessageType.KAFKA_IDEMPOTENCY_UNAVAILABLE);
    }

    @Test
    @DisplayName("releaseOnFailure: Redis hatasında fail-secure olarak KAFKA_IDEMPOTENCY_UNAVAILABLE fırlatmalı")
    void releaseOnFailure_whenRedisFails_shouldThrowKafkaIdempotencyUnavailable() {
        RedisException redisException = new RedisException("Redis delete timeout");
        when(redissonClient.<String>getBucket(anyString(), eq(StringCodec.INSTANCE))).thenReturn(bucket);
        when(bucket.delete()).thenThrow(redisException);

        assertThatThrownBy(() -> idempotencyService.releaseOnFailure(CONSUMER_GROUP, OUTBOX_EVENT_ID))
                .isInstanceOf(BaseException.class)
                .hasCause(redisException)
                .extracting(ex -> ((BaseException) ex).getMessageType())
                .isEqualTo(MessageType.KAFKA_IDEMPOTENCY_UNAVAILABLE);
    }

    @Test
    @DisplayName("Boş consumerGroup veya outboxEventId verildiğinde Redis'e gitmeden IllegalArgumentException fırlatmalı")
    void operations_whenBlankArguments_shouldThrowIllegalArgumentException() {
        assertThatThrownBy(() -> idempotencyService.tryAcquireProcessing(" ", OUTBOX_EVENT_ID))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> idempotencyService.markProcessed(CONSUMER_GROUP, ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> idempotencyService.releaseOnFailure(null, OUTBOX_EVENT_ID))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(redissonClient);
    }
}
