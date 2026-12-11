package com.eyyupcankat.ticketreservation.notification.kafka;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Service;

/**
 * {@link KafkaConsumerIdempotencyService} arayüzünün Redis (Redisson) tabanlı dağıtık implementasyonu.
 *
 * <p><b>Mimari Tasarım ve Fail-Secure Davranışı:</b>
 * <ul>
 *   <li><b>Anahtar Şeması:</b> {@code kafka:processed:<consumerGroup>:<outboxEventId>} formatı
 *       kullanılarak farklı tüketici gruplarının aynı olayı birbirinden bağımsız takip etmesi sağlanır.</li>
 *   <li><b>İki Aşamalı TTL Stratejisi:</b> İşlem başlarken {@code PROCESSING} durumu 60 saniyelik
 *       kısa bir TTL ile atomik ({@code SETNX}) yazılır; tüketici çökerse kayıt otomatik düşer.
 *       İşlem başarıyla tamamlandığında {@code DONE} durumu 24 saatlik TTL ile mühürlenir.</li>
 *   <li><b>Fail-Secure İlkesi:</b> Redis erişim hataları kesinlikle yutulmaz veya sessizce
 *       {@code true/false} döndürülmez; hata loglanır ve kök neden korunarak
 *       {@link MessageType#KAFKA_IDEMPOTENCY_UNAVAILABLE} ile {@link BaseException} fırlatılır.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RedissonKafkaConsumerIdempotencyService implements KafkaConsumerIdempotencyService {

    private static final String KEY_PREFIX = "kafka:processed:";
    private static final String STATUS_PROCESSING = "PROCESSING";
    private static final String STATUS_DONE = "DONE";
    private static final Duration PROCESSING_TTL = Duration.ofSeconds(60);
    private static final Duration PROCESSED_TTL = Duration.ofHours(24);

    private final RedissonClient redissonClient;

    /**
     * Redis üzerinde {@code SETNX} ({@code setIfAbsent}) kullanarak olay için atomik işleme kilidi alır.
     *
     * @param consumerGroup Kafka consumer group adı (boş olamaz)
     * @param outboxEventId olayın tekil outbox kimliği (boş olamaz)
     * @return kilit başarıyla alındıysa {@code true}, kayıt zaten mevcutsa {@code false}
     * @throws IllegalArgumentException {@code consumerGroup} veya {@code outboxEventId} null/boş ise
     * @throws BaseException            Redis iletişiminde hata oluşursa ({@link MessageType#KAFKA_IDEMPOTENCY_UNAVAILABLE})
     */
    @Override
    public boolean tryAcquireProcessing(String consumerGroup, String outboxEventId) {
        String key = buildKey(consumerGroup, outboxEventId);
        try {
            RBucket<String> bucket = redissonClient.getBucket(key, StringCodec.INSTANCE);
            return bucket.setIfAbsent(STATUS_PROCESSING, PROCESSING_TTL);
        } catch (RuntimeException ex) {
            throw idempotencyUnavailable("tryAcquireProcessing", key, ex);
        }
    }

    /**
     * Olayın işlendiğini 24 saatlik TTL ile {@code DONE} olarak işaretler.
     *
     * @param consumerGroup Kafka consumer group adı (boş olamaz)
     * @param outboxEventId olayın tekil outbox kimliği (boş olamaz)
     * @throws IllegalArgumentException {@code consumerGroup} veya {@code outboxEventId} null/boş ise
     * @throws BaseException            Redis iletişiminde hata oluşursa ({@link MessageType#KAFKA_IDEMPOTENCY_UNAVAILABLE})
     */
    @Override
    public void markProcessed(String consumerGroup, String outboxEventId) {
        String key = buildKey(consumerGroup, outboxEventId);
        try {
            RBucket<String> bucket = redissonClient.getBucket(key, StringCodec.INSTANCE);
            bucket.set(STATUS_DONE, PROCESSED_TTL);
        } catch (RuntimeException ex) {
            throw idempotencyUnavailable("markProcessed", key, ex);
        }
    }

    /**
     * Başarısız işleme sonrasında geçici idempotency kaydını Redis'ten siler.
     *
     * @param consumerGroup Kafka consumer group adı (boş olamaz)
     * @param outboxEventId olayın tekil outbox kimliği (boş olamaz)
     * @throws IllegalArgumentException {@code consumerGroup} veya {@code outboxEventId} null/boş ise
     * @throws BaseException            Redis iletişiminde hata oluşursa ({@link MessageType#KAFKA_IDEMPOTENCY_UNAVAILABLE})
     */
    @Override
    public void releaseOnFailure(String consumerGroup, String outboxEventId) {
        String key = buildKey(consumerGroup, outboxEventId);
        try {
            RBucket<String> bucket = redissonClient.getBucket(key, StringCodec.INSTANCE);
            bucket.delete();
        } catch (RuntimeException ex) {
            throw idempotencyUnavailable("releaseOnFailure", key, ex);
        }
    }

    private String buildKey(String consumerGroup, String outboxEventId) {
        if (consumerGroup == null || consumerGroup.isBlank()) {
            throw new IllegalArgumentException("consumerGroup must not be null or blank");
        }
        if (outboxEventId == null || outboxEventId.isBlank()) {
            throw new IllegalArgumentException("outboxEventId must not be null or blank");
        }
        return KEY_PREFIX + consumerGroup + ":" + outboxEventId;
    }

    private BaseException idempotencyUnavailable(String operation, String key, RuntimeException ex) {
        log.error("Kafka idempotency Redis operation '{}' failed for key='{}': {}",
                operation, key, ex.getMessage(), ex);
        BaseException baseException = new BaseException(MessageType.KAFKA_IDEMPOTENCY_UNAVAILABLE, ex.getMessage());
        // Orijinal RedisException neden zincirinin (cause chain) kaybolmaması için initCause atanır.
        baseException.initCause(ex);
        return baseException;
    }
}
