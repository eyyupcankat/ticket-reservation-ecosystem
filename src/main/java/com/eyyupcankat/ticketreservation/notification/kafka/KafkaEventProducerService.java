package com.eyyupcankat.ticketreservation.notification.kafka;

import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;

/**
 * Transactional Outbox kayıtlarını Apache Kafka broker'ına yayınlamak için soyutlama sözleşmesi.
 *
 * <p><b>Mimarideki Rolü (SOLID - Dependency Inversion Principle):</b>
 * <ul>
 *   <li>{@code OutboxPublisherService} gibi üst katman zamanlayıcı servisleri doğrudan Spring'in
 *       {@code KafkaTemplate} sınıfına veya somut producer implementasyonuna bağımlı kalmaz; yalnızca
 *       bu arayüz üzerinden mesaj yayınlar.</li>
 *   <li>Birim testlerde (mocking) ve ileride farklı mesajlaşma altyapılarına (veya dekoratörlere:
 *       metrik/tracing sarmalayıcıları) geçişte sıfır yan etki sağlar.</li>
 *   <li><b>Tüketici Idempotency ve İzlenebilirlik Sözleşmesi:</b> Her yayınlanan Kafka kaydına
 *       {@link #HEADER_OUTBOX_EVENT_ID} (tüketici tarafında tekil işleme / deduplication anahtarı) ve
 *       {@link #HEADER_EVENT_TYPE} (olay tipine göre deserialize/yönlendirme metadata'sı) header'ları eklenir.</li>
 * </ul>
 */
public interface KafkaEventProducerService {

    /**
     * Tüketici (consumer) servislerin aynı outbox olayını birden fazla kez işlemesini (at-least-once
     * delivery kaynaklı duplicate tüketim) önlemek için taşıdığı benzersiz OutboxEvent UUID başlığı.
     */
    String HEADER_OUTBOX_EVENT_ID = "X-Outbox-Event-Id";

    /**
     * Yayınlanan olayın domain adını (ör. {@code TicketPurchasedEvent}) taşıyan Kafka header anahtarı.
     */
    String HEADER_EVENT_TYPE = "X-Event-Type";

    /**
     * Verilen {@link OutboxEvent} kaydını olay tipine karşılık gelen Kafka topic'ine senkron broker
     * onayı ({@code acks=all}) bekleyerek yayınlar.
     *
     * <p><b>Hata ve Fail-Secure Sözleşmesi:</b>
     * <ul>
     *   <li>Olay veya olay tipi geçersizse ({@code null}) sessizce atlanmaz; {@code UNKNOWN_OUTBOX_EVENT_TYPE}
     *       ile {@code BaseException} fırlatılır.</li>
     *   <li>Broker erişim hatası, zaman aşımı veya kesinti (interrupt) durumunda {@code KAFKA_PUBLISH_FAILED}
     *       ile {@code BaseException} fırlatılarak poller'ın retry/backoff mekanizmasını tetiklemesi sağlanır.</li>
     * </ul>
     *
     * @param event Kafka'ya yayınlanacak outbox olay kaydı
     */
    void publish(OutboxEvent event);
}
