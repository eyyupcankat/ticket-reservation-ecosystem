package com.eyyupcankat.ticketreservation.notification.kafka;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * {@link KafkaEventProducerService} arayüzünün Apache Kafka ({@link KafkaTemplate}) tabanlı somut implementasyonu.
 *
 * <p><b>Mimarideki Rolü:</b>
 * <ul>
 *   <li><b>Senkron Broker Onayı (Guaranteed Delivery):</b> {@code kafkaTemplate.send(...).get(timeout)}
 *       çağrısı ile broker'dan {@code acks=all} onayı gelene kadar beklenir. Böylece mesaj gerçekten
 *       Kafka log'una yazılmadan {@code OutboxEvent} kaydı {@code SENT} olarak işaretlenmez.</li>
 *   <li><b>Sıralama Garantisi (Ordering per Aggregate):</b> Mesajın partition anahtarı (key) olarak
 *       {@code event.getAggregateId().toString()} kullanılır. Aynı bilet veya kullanıcıya ait tüm olaylar
 *       aynı partition'a düşerek kronolojik sırasını korur.</li>
 *   <li><b>Tip Güvenli Topic Çözümleme (Fail-Secure):</b> Hedef topic adı yalnızca
 *       {@link OutboxEventType#getTopicName()} üzerinden çözülür; bilinmeyen veya {@code null} olay tipleri
 *       için varsayılan topic'e düşülmez, açıkça {@link BaseException} fırlatılır.</li>
 *   <li><b>Hassas Veri Koruması:</b> OTP gibi hassas payload'ların loglara sızmaması için
 *       {@code payloadJson} içeriği hiçbir log seviyesinde yazdırılmaz.</li>
 * </ul>
 */
@Slf4j
@Service
public class KafkaEventProducerServiceImpl implements KafkaEventProducerService {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final long sendTimeoutSeconds;

    /**
     * Kafka producer servisini gerekli {@link KafkaTemplate} ve gönderim zaman aşımı değeriyle başlatır.
     *
     * @param kafkaTemplate      Kafka broker'ına string key/value mesajları gönderen Spring şablonu
     * @param sendTimeoutSeconds broker onayı için beklenecek maksimum süre (saniye, varsayılan: 5)
     */
    public KafkaEventProducerServiceImpl(
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${app.outbox.send-timeout-seconds:5}") long sendTimeoutSeconds) {
        this.kafkaTemplate = kafkaTemplate;
        this.sendTimeoutSeconds = sendTimeoutSeconds;
    }

    /**
     * Outbox kaydını doğrular, izlenebilirlik/idempotency header'larını ekler ve Kafka broker'ından
     * senkron onay alana kadar yayınlama işlemini gerçekleştirir.
     *
     * <p><b>İş Akışı:</b>
     * <ol>
     *   <li><b>Fail-Secure Doğrulama:</b> {@code event} veya {@code event.getEventType()} {@code null} ise
     *       {@link MessageType#UNKNOWN_OUTBOX_EVENT_TYPE} ile {@link BaseException} fırlatılır.</li>
     *   <li><b>Kayıt Oluşturma:</b> Topic adı {@link OutboxEventType#getTopicName()} üzerinden alınır;
     *       partition key olarak {@code aggregateId} atanır ve UTF-8 kodlu {@code X-Outbox-Event-Id} ile
     *       {@code X-Event-Type} header'ları {@link ProducerRecord} üzerine eklenir.</li>
     *   <li><b>Senkron Gönderim:</b> {@code kafkaTemplate.send(record).get(sendTimeoutSeconds, TimeUnit.SECONDS)}
     *       çağrısı ile broker onayı beklenir.</li>
     *   <li><b>Hata Yönetimi:</b> {@link InterruptedException} durumunda mevcut thread'in interrupt bayrağı
     *       geri yüklenir; tüm gönderim hataları kök neden ({@code cause}) korunarak
     *       {@link MessageType#KAFKA_PUBLISH_FAILED} içeren {@link BaseException} olarak fırlatılır.</li>
     * </ol>
     *
     * @param event Kafka'ya yayınlanacak outbox olay kaydı
     * @throws BaseException olay tipi geçersizse ({@code UNKNOWN_OUTBOX_EVENT_TYPE}) veya Kafka gönderimi
     *                       başarısız/zaman aşımına uğrarsa ({@code KAFKA_PUBLISH_FAILED})
     */
    @Override
    public void publish(OutboxEvent event) {
        if (event == null || event.getEventType() == null) {
            throw new BaseException(MessageType.UNKNOWN_OUTBOX_EVENT_TYPE, "null");
        }

        OutboxEventType eventType = event.getEventType();
        String topic = eventType.getTopicName();
        String eventId = event.getId() != null ? event.getId().toString() : "unknown";

        if (event.getId() == null || event.getAggregateId() == null || event.getPayloadJson() == null) {
            throw buildPublishFailedException(
                    eventId,
                    topic,
                    "Outbox event is missing required fields (id, aggregateId, or payloadJson)",
                    null
            );
        }

        String partitionKey = event.getAggregateId().toString();
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, partitionKey, event.getPayloadJson());

        // Kafka header'ları ham byte dizisi taşır; platform bağımsız tutarlılık için UTF-8 sabitlenir.
        record.headers()
                .add(HEADER_OUTBOX_EVENT_ID, eventId.getBytes(StandardCharsets.UTF_8))
                .add(HEADER_EVENT_TYPE, eventType.getEventName().getBytes(StandardCharsets.UTF_8));

        try {
            // Asenkron CompletableFuture üzerinde sınırlı süreli .get() çağrısı yaparak
            // broker acks=all onayını garanti altına alıyoruz; aksi halde outbox kaydı SENT işaretlenemez.
            SendResult<String, String> sendResult = kafkaTemplate.send(record)
                    .get(sendTimeoutSeconds, TimeUnit.SECONDS);

            if (sendResult != null && sendResult.getRecordMetadata() != null) {
                log.debug("Published outbox event [id={}, type={}] to topic [{}] (partition={}, offset={})",
                        eventId,
                        eventType.getEventName(),
                        topic,
                        sendResult.getRecordMetadata().partition(),
                        sendResult.getRecordMetadata().offset());
            } else {
                log.debug("Published outbox event [id={}, type={}] to topic [{}]",
                        eventId, eventType.getEventName(), topic);
            }
        } catch (InterruptedException ex) {
            // Thread interrupt sinyali yutulmamalı; JVM/scheduler kapanış sinyallerinin doğru çalışması için bayrak korunur.
            Thread.currentThread().interrupt();
            log.error("Interrupted while publishing outbox event [id={}, type={}] to topic [{}]",
                    eventId, eventType.getEventName(), topic, ex);
            throw buildPublishFailedException(
                    eventId,
                    topic,
                    "Thread interrupted while waiting for Kafka broker acknowledgement",
                    ex
            );
        } catch (TimeoutException ex) {
            log.error("Timed out after {}s publishing outbox event [id={}, type={}] to topic [{}]",
                    sendTimeoutSeconds, eventId, eventType.getEventName(), topic, ex);
            throw buildPublishFailedException(
                    eventId,
                    topic,
                    "Timed out after " + sendTimeoutSeconds + "s waiting for Kafka broker acknowledgement",
                    ex
            );
        } catch (ExecutionException ex) {
            Throwable rootCause = ex.getCause() != null ? ex.getCause() : ex;
            log.error("Kafka broker rejected outbox event [id={}, type={}] for topic [{}]",
                    eventId, eventType.getEventName(), topic, rootCause);
            throw buildPublishFailedException(eventId, topic, rootCause.getMessage(), rootCause);
        } catch (RuntimeException ex) {
            if (ex instanceof BaseException) {
                throw ex;
            }
            log.error("Unexpected runtime error publishing outbox event [id={}, type={}] to topic [{}]",
                    eventId, eventType.getEventName(), topic, ex);
            throw buildPublishFailedException(eventId, topic, ex.getMessage(), ex);
        }
    }

    /**
     * {@link BaseException} sınıfı doğrudan {@code Throwable} alan bir kurucuya sahip olmadığından,
     * kök hatayı (cause) kaybetmeden {@link Throwable#initCause(Throwable)} ile bağlayarak
     * {@link MessageType#KAFKA_PUBLISH_FAILED} istisnası üretir.
     */
    private BaseException buildPublishFailedException(String eventId, String topic, String reason, Throwable cause) {
        String safeReason = (reason != null && !reason.isBlank())
                ? reason
                : (cause != null ? cause.getClass().getSimpleName() : "Unknown publish error");

        BaseException exception = new BaseException(
                MessageType.KAFKA_PUBLISH_FAILED,
                eventId,
                topic,
                safeReason
        );
        if (cause != null) {
            exception.initCause(cause);
        }
        return exception;
    }
}
