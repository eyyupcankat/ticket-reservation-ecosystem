package com.eyyupcankat.ticketreservation.notification.kafka;

/**
 * Dağıtık Kafka tüketicilerinde (Consumer) "en az bir kez teslimat" (At-Least-Once Delivery)
 * semantiğinden kaynaklanabilecek mükerrer mesaj işlemeyi engelleyen idempotency sözleşmesi.
 *
 * <p><b>Çalışma Akışı:</b>
 * <ol>
 *   <li>Tüketici mesajı aldığında {@link #tryAcquireProcessing(String, String)} ile atomik olarak
 *       işleme kilidi/durumu edinmeye çalışır. {@code false} dönerse mesaj zaten işlenmekte veya
 *       işlenmiştir; tüketici işlemi güvenle atlar.</li>
 *   <li>İş mantığı başarıyla tamamlandığında {@link #markProcessed(String, String)} çağrılarak
 *       olay kalıcı TTL süresi boyunca tamamlandı olarak işaretlenir.</li>
 *   <li>İş mantığı sırasında beklenmeyen bir hata oluşursa {@link #releaseOnFailure(String, String)}
 *       ile geçici işleme kilidi serbest bırakılır; böylece Kafka yeniden denemesi (retry) veya
 *       DLT mekanizması mesajı tekrar işleyebilir.</li>
 * </ol>
 */
public interface KafkaConsumerIdempotencyService {

    /**
     * Belirtilen tüketici grubu ve outbox olay kimliği için atomik olarak işleme hakkı edinir.
     *
     * @param consumerGroup Kafka consumer group adı
     * @param outboxEventId olayın tekil outbox kimliği (Kafka mesaj header'ından alınır)
     * @return işleme hakkı ilk kez edinildiyse {@code true}, olay zaten işleniyor veya işlendiyse {@code false}
     */
    boolean tryAcquireProcessing(String consumerGroup, String outboxEventId);

    /**
     * Olayın belirtilen tüketici grubu tarafından başarıyla işlendiğini kalıcı olarak işaretler.
     *
     * @param consumerGroup Kafka consumer group adı
     * @param outboxEventId olayın tekil outbox kimliği
     */
    void markProcessed(String consumerGroup, String outboxEventId);

    /**
     * İşleme sırasında hata oluştuğunda geçici {@code PROCESSING} kaydını temizleyerek
     * sonraki yeniden denemelerin önünü açar.
     *
     * @param consumerGroup Kafka consumer group adı
     * @param outboxEventId olayın tekil outbox kimliği
     */
    void releaseOnFailure(String consumerGroup, String outboxEventId);
}
