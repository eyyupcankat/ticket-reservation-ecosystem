package com.eyyupcankat.ticketreservation.notification.kafka;

import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

/**
 * Tüm domain Kafka topic'lerinin Dead Letter Topic ({@code *.DLT}) karşılıklarını dinleyen
 * ve işlenemeyen (poison-pill veya yeniden deneme limiti aşılmış) kayıtları yapısal olarak
 * kayıt altına alan tüketici servisi.
 *
 * <p><b>Mimarideki Rolü ve Güvenlik Tasarımı:</b>
 * <ul>
 *   <li><b>İzole Container Factory ({@code dltKafkaListenerContainerFactory}):</b> Bu dinleyici,
 *       {@code DeadLetterPublishingRecoverer} içermeyen ve retry yapmayan özel bir factory ile
 *       çalışır; böylece bir DLT mesajı işlenirken asla {@code *.DLT.DLT} sonsuz döngüsü oluşmaz.</li>
 *   <li><b>Sıfır İstisna Politikası (Never-Throw):</b> DLT tüketicisi yalnızca gözlemlenebilirlik
 *       (observability) ve operasyonel alarm amaçlı yapısal hata logu üretir; hiçbir koşulda
 *       dışarıya istisna fırlatmaz.</li>
 *   <li><b>Hassas Veri Koruması:</b> {@code auth-otp-requested.DLT} gibi topic'lerde OTP veya
 *       kişisel veri bulunabileceğinden ham mesaj gövdesi ({@code payload}) loglanmaz; yalnızca
 *       tanısal metadata alanları ({@code topic}, {@code partition}, {@code offset},
 *       {@code outboxEventId}, {@code eventType}, {@code exceptionMessage}) loglanır.</li>
 * </ul>
 */
@Slf4j
@Service
public class DeadLetterConsumerService {

    /**
     * DLT dinleyicisi için kullanılan izole consumer group kimliği.
     */
    public static final String DLT_CONSUMER_GROUP = "dlt-consumer-group";

    /**
     * Sistemdeki tüm domain olaylarının {@code .DLT} topic'lerinden gelen başarısız mesajları
     * tüketir ve yapısal {@code error} logu üretir.
     *
     * @param topic            mesajın okunduğu DLT topic adı
     * @param partition        mesajın bulunduğu partition numarası
     * @param offset           mesajın partition içindeki offset değeri
     * @param exceptionMessage ana tüketicide oluşan ve {@link KafkaHeaders#DLT_EXCEPTION_MESSAGE}
     *                         başlığına yazılan hata açıklaması (opsiyonel)
     * @param outboxEventId    ilgili outbox olayının tekil UUID değeri (opsiyonel)
     * @param eventType        ilgili domain olayının adı (opsiyonel)
     * @param payload          ham mesaj gövdesi (güvenlik gereği loglanmaz; Spring mesaj bağlama uyumu için alınır)
     */
    @KafkaListener(
            topics = {
                    "ticket-purchased.DLT",
                    "ticket-refund-requested.DLT",
                    "ticket-refunded.DLT",
                    "auth-otp-requested.DLT",
                    "refund-surge-alert.DLT",
                    "payment-compensation-failed.DLT"
            },
            groupId = DLT_CONSUMER_GROUP,
            containerFactory = "dltKafkaListenerContainerFactory"
    )
    public void consumeDeadLetter(
            @Header(KafkaHeaders.RECEIVED_TOPIC) String topic,
            @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
            @Header(KafkaHeaders.OFFSET) long offset,
            @Header(name = KafkaHeaders.DLT_EXCEPTION_MESSAGE, required = false) String exceptionMessage,
            @Header(name = KafkaEventProducerService.HEADER_OUTBOX_EVENT_ID, required = false) String outboxEventId,
            @Header(name = KafkaEventProducerService.HEADER_EVENT_TYPE, required = false) String eventType,
            @Payload(required = false) String payload) {
        // DLT tüketicisi hiçbir durumda exception fırlatmamalıdır; aksi halde offset commit
        // sürecinde gereksiz hata gürültüsü oluşur.
        try {
            log.error(
                    "DLT record received: topic={}, partition={}, offset={}, outboxEventId={}, eventType={}, exceptionMessage={}",
                    topic,
                    partition,
                    offset,
                    outboxEventId != null ? outboxEventId : "N/A",
                    eventType != null ? eventType : "N/A",
                    exceptionMessage != null ? exceptionMessage : "N/A"
            );
        } catch (RuntimeException ex) {
            log.error("Unexpected error while logging DLT record for topic={}: {}", topic, ex.getMessage());
        }
    }
}
