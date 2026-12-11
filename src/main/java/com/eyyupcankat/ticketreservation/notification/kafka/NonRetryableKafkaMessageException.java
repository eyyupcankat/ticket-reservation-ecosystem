package com.eyyupcankat.ticketreservation.notification.kafka;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;

/**
 * Geçersiz başlık (header), bozuk JSON payload veya eksik zorunlu alan içeren
 * Kafka mesajlarını temsil eden, yeniden denenmemesi (non-retryable) gereken istisna sınıfı.
 *
 * <p><b>Neden Ayrı Bir Alt Sınıf Olarak Tasarlandı?</b>
 * <ul>
 *   <li><b>Seçici DLT Yönlendirmesi:</b> Spring Kafka {@code DefaultErrorHandler} yapısında
 *       {@link BaseException} doğrudan non-retryable olarak işaretlenseydi, geçici altyapı
 *       hataları fırlatan {@link MessageType#KAFKA_IDEMPOTENCY_UNAVAILABLE} gibi
 *       {@code BaseException} türevleri de yeniden denenmeden doğrudan Dead Letter Topic'e (DLT)
 *       düşerdi.</li>
 *   <li><b>Poison-Pill İzolasyonu:</b> Bu alt sınıf yalnızca kalıcı veri/şema hatalarını
 *       (ör. eksik {@code X-Outbox-Event-Id}, geçersiz JSON veya null zorunlu alan) temsil eder.
 *       Böylece {@code DefaultErrorHandler} bu hataları beklemeden (0 retry) doğrudan
 *       {@code *.DLT} topic'ine aktarırken, geçici Redis/altyapı hatalarını güvenle yeniden
 *       deneyebilir.</li>
 * </ul>
 */
public class NonRetryableKafkaMessageException extends BaseException {

    /**
     * Belirtilen hata nedeni ile yeni bir kalıcı Kafka mesajı istisnası oluşturur.
     *
     * @param reason mesajın neden geçersiz olduğunu açıklayan detay bilgisi
     */
    public NonRetryableKafkaMessageException(String reason) {
        super(MessageType.INVALID_KAFKA_MESSAGE, reason);
    }

    /**
     * Belirtilen hata nedeni ve kök neden istisnası ile yeni bir kalıcı Kafka mesajı istisnası oluşturur.
     *
     * @param reason mesajın neden geçersiz olduğunu açıklayan detay bilgisi
     * @param cause  altta yatan kök istisna (ör. {@code JsonProcessingException}); {@code null} ise yoksayılır
     */
    public NonRetryableKafkaMessageException(String reason, Throwable cause) {
        super(MessageType.INVALID_KAFKA_MESSAGE, reason);
        if (cause != null) {
            initCause(cause);
        }
    }
}
