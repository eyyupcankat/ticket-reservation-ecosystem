package com.eyyupcankat.ticketreservation.common.config;

import com.eyyupcankat.ticketreservation.notification.kafka.NonRetryableKafkaMessageException;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Apache Kafka topic ve Dead Letter Topic (DLT) tanımlarını yöneten merkezi yapılandırma sınıfı.
 *
 * <p><b>Mimarideki Rolü:</b>
 * <ul>
 *   <li><b>Otomatik Topic Provisioning:</b> Spring Kafka {@code KafkaAdmin} altyapısı üzerinden
 *       uygulama ayağa kalkarken sistemde kullanılan 6 ana domain topic'i ile bunların 6 adet
 *       {@code .DLT} (Dead Letter Topic) karşılığını broker üzerinde bildirimli (declarative) olarak oluşturur.</li>
 *   <li><b>Tek Doğruluk Kaynağı (SSOT):</b> Topic adları doğrudan {@link OutboxEventType#getTopicName()}
 *       enum sabitlerinden türetilir; böylece producer, poller ve topic tanımları arasında isim kayması
 *       (typo / drift) riski ortadan kaldırılır.</li>
 *   <li><b>Ortam Bazlı Ölçeklenebilirlik:</b> Partition ve replication factor değerleri kod içine gömülmez;
 *       {@code app.kafka.topic.partitions} ve {@code app.kafka.topic.replicas} özellikleriyle
 *       yerel geliştirme (tek broker, replica=1) ve üretim (çoklu broker, replica=3) ortamlarına
 *       sıfır kod değişikliğiyle uyarlanır.</li>
 * </ul>
 */
@Configuration
public class KafkaConfig {

    /**
     * Tüketilemeyen (poison-pill veya max retry aşımı) mesajların yönlendirileceği
     * Dead Letter Topic (DLT) soneki.
     */
    public static final String DLT_SUFFIX = ".DLT";

    // Partition sayısı arttıkça aynı consumer group içinde paralel tüketim kapasitesi artar;
    // varsayılan 3 değeri yerel testlerde sıralama (aggregateId partition key) ve paralelliği dengeler.
    private final int partitions;

    // Replication factor broker sayısını aşamaz; yerel tek-node Kafka kurulumunda 1 olmalıdır.
    private final int replicas;

    /**
     * Ortam yapılandırmasından partition ve replica değerlerini enjekte eder.
     *
     * @param partitions oluşturulacak her topic için partition sayısı (varsayılan: 3)
     * @param replicas   oluşturulacak her topic için replication factor değeri (varsayılan: 1)
     */
    public KafkaConfig(
            @Value("${app.kafka.topic.partitions:3}") int partitions,
            @Value("${app.kafka.topic.replicas:1}") int replicas) {
        this.partitions = partitions;
        this.replicas = replicas;
    }

    /**
     * Bilet satın alma başarı olayları için ana Kafka topic bean'ini oluşturur ({@code ticket-purchased}).
     *
     * @return {@code ticket-purchased} topic tanımı
     */
    @Bean
    public NewTopic ticketPurchasedTopic() {
        return buildTopic(OutboxEventType.TICKET_PURCHASED.getTopicName());
    }

    /**
     * Bilet satın alma olaylarının işlenemeyen kayıtları için DLT topic bean'ini oluşturur ({@code ticket-purchased.DLT}).
     *
     * @return {@code ticket-purchased.DLT} topic tanımı
     */
    @Bean
    public NewTopic ticketPurchasedDltTopic() {
        return buildDltTopic(OutboxEventType.TICKET_PURCHASED);
    }

    /**
     * Bilet iade talebi olayları için ana Kafka topic bean'ini oluşturur ({@code ticket-refund-requested}).
     *
     * @return {@code ticket-refund-requested} topic tanımı
     */
    @Bean
    public NewTopic ticketRefundRequestedTopic() {
        return buildTopic(OutboxEventType.TICKET_REFUND_REQUESTED.getTopicName());
    }

    /**
     * Bilet iade talebi olaylarının işlenemeyen kayıtları için DLT topic bean'ini oluşturur ({@code ticket-refund-requested.DLT}).
     *
     * @return {@code ticket-refund-requested.DLT} topic tanımı
     */
    @Bean
    public NewTopic ticketRefundRequestedDltTopic() {
        return buildDltTopic(OutboxEventType.TICKET_REFUND_REQUESTED);
    }

    /**
     * Bilet iade tamamlandı olayları için ana Kafka topic bean'ini oluşturur ({@code ticket-refunded}).
     *
     * @return {@code ticket-refunded} topic tanımı
     */
    @Bean
    public NewTopic ticketRefundedTopic() {
        return buildTopic(OutboxEventType.TICKET_REFUNDED.getTopicName());
    }

    /**
     * Bilet iade tamamlandı olaylarının işlenemeyen kayıtları için DLT topic bean'ini oluşturur ({@code ticket-refunded.DLT}).
     *
     * @return {@code ticket-refunded.DLT} topic tanımı
     */
    @Bean
    public NewTopic ticketRefundedDltTopic() {
        return buildDltTopic(OutboxEventType.TICKET_REFUNDED);
    }

    /**
     * Kimlik doğrulama OTP talep olayları için ana Kafka topic bean'ini oluşturur ({@code auth-otp-requested}).
     *
     * @return {@code auth-otp-requested} topic tanımı
     */
    @Bean
    public NewTopic authOtpRequestedTopic() {
        return buildTopic(OutboxEventType.AUTH_OTP_REQUESTED.getTopicName());
    }

    /**
     * Kimlik doğrulama OTP olaylarının işlenemeyen kayıtları için DLT topic bean'ini oluşturur ({@code auth-otp-requested.DLT}).
     *
     * @return {@code auth-otp-requested.DLT} topic tanımı
     */
    @Bean
    public NewTopic authOtpRequestedDltTopic() {
        return buildDltTopic(OutboxEventType.AUTH_OTP_REQUESTED);
    }

    /**
     * Anormal iade artışı (fraud / operasyonel uyarı) olayları için ana Kafka topic bean'ini oluşturur ({@code refund-surge-alert}).
     *
     * @return {@code refund-surge-alert} topic tanımı
     */
    @Bean
    public NewTopic refundSurgeAlertTopic() {
        return buildTopic(OutboxEventType.REFUND_SURGE_ALERT.getTopicName());
    }

    /**
     * Anormal iade artışı olaylarının işlenemeyen kayıtları için DLT topic bean'ini oluşturur ({@code refund-surge-alert.DLT}).
     *
     * @return {@code refund-surge-alert.DLT} topic tanımı
     */
    @Bean
    public NewTopic refundSurgeAlertDltTopic() {
        return buildDltTopic(OutboxEventType.REFUND_SURGE_ALERT);
    }

    /**
     * Ödeme telafi (compensation) hatası olayları için ana Kafka topic bean'ini oluşturur ({@code payment-compensation-failed}).
     *
     * @return {@code payment-compensation-failed} topic tanımı
     */
    @Bean
    public NewTopic paymentCompensationFailedTopic() {
        return buildTopic(OutboxEventType.PAYMENT_COMPENSATION_FAILED.getTopicName());
    }

    /**
     * Ödeme telafi hatası olaylarının işlenemeyen kayıtları için DLT topic bean'ini oluşturur ({@code payment-compensation-failed.DLT}).
     *
     * @return {@code payment-compensation-failed.DLT} topic tanımı
     */
    @Bean
    public NewTopic paymentCompensationFailedDltTopic() {
        return buildDltTopic(OutboxEventType.PAYMENT_COMPENSATION_FAILED);
    }

    private NewTopic buildDltTopic(OutboxEventType eventType) {
        return buildTopic(eventType.getTopicName() + DLT_SUFFIX);
    }

    private NewTopic buildTopic(String topicName) {
        return TopicBuilder.name(topicName)
                .partitions(partitions)
                .replicas(replicas)
                .build();
    }

    /**
     * Ana domain topic'lerini dinleyen consumer'lar için birincil Kafka listener container factory bean'ini oluşturur.
     *
     * <p><b>Hata Yönetimi ve Yeniden Deneme (Retry + DLT) Stratejisi:</b>
     * <ul>
     *   <li><b>Backoff Politikası:</b> Geçici hatalarda (ör. Redis/ağ kesintisi) 1000 ms aralıkla
     *       en fazla 2 kez yeniden deneme yapılır (1 ilk deneme + 2 retry = toplam 3 deneme).</li>
     *   <li><b>Dead Letter Topic (DLT) Yönlendirmesi:</b> Tüm denemeler tükendiğinde veya yeniden
     *       denenmeyecek (non-retryable) bir istisna fırlatıldığında {@link DeadLetterPublishingRecoverer}
     *       kaydı orijinal başlıklarıyla (headers) birlikte {@code <original-topic>.DLT} topic'ine aktarır.</li>
     *   <li><b>Seçici Non-Retryable İstisnalar:</b> Yalnızca kalıcı veri/şema hataları
     *       ({@link JsonProcessingException}, {@link IllegalArgumentException},
     *       {@link NonRetryableKafkaMessageException}) hemen DLT'ye yönlendirilir; geçici altyapı
     *       hatalarını temsil edebilen {@code BaseException.class} kesinlikle bu listeye eklenmez.</li>
     * </ul>
     *
     * @param consumerFactory Spring Kafka tarafından sağlanan string key/value consumer factory
     * @param kafkaTemplate   başarısız kayıtları {@code .DLT} topic'ine yayınlamak için kullanılan template
     * @return DLT ve retry politikası yapılandırılmış birincil {@link ConcurrentKafkaListenerContainerFactory}
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
            ConsumerFactory<String, String> consumerFactory,
            KafkaTemplate<String, String> kafkaTemplate) {
        // Spring Kafka varsayılan olarak "-dlt" sonekini kullanır; bu projedeki topic adlandırma standardı ".DLT" (DLT_SUFFIX) olduğu için
        // hedef topic ve partition açıkça çözümlenerek kayıtların <original-topic>.DLT topic'ine gitmesi sağlanır.
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, ex) -> new TopicPartition(record.topic() + DLT_SUFFIX, record.partition())
        );
        // 1 ilk deneme + 2 yeniden deneme (1000 ms sabit aralık) = toplam 3 deneme.
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 2L));

        // BaseException.class burada EKLENMEZ; aksi halde KAFKA_IDEMPOTENCY_UNAVAILABLE gibi geçici
        // altyapı hataları da yeniden denenmeden doğrudan DLT'ye düşerdi.
        errorHandler.addNotRetryableExceptions(
                JsonProcessingException.class,
                IllegalArgumentException.class,
                NonRetryableKafkaMessageException.class
        );

        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(errorHandler);
        return factory;
    }

    /**
     * Dead Letter Topic ({@code *.DLT}) dinleyicileri için izole edilmiş listener container factory bean'ini oluşturur.
     *
     * <p><b>Sonsuz Döngü Koruması:</b> Bu factory üzerinde {@link DeadLetterPublishingRecoverer}
     * kesinlikle tanımlanmaz ve {@link FixedBackOff} {@code (0L, 0L)} olarak ayarlanır. Böylece
     * {@code DeadLetterConsumerService} içinde beklenmeyen bir hata oluşsa dahi kayıt
     * {@code *.DLT.DLT} gibi sonsuz bir zincire yönlendirilmez; hata loglanır ve offset commit edilir.
     *
     * @param consumerFactory Spring Kafka tarafından sağlanan string key/value consumer factory
     * @return recoverer ve retry içermeyen izole DLT {@link ConcurrentKafkaListenerContainerFactory}
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> dltKafkaListenerContainerFactory(
            ConsumerFactory<String, String> consumerFactory) {
        // Recoverer yok ve retry=0: hata yalnızca loglanır ve offset commit edilerek *.DLT.DLT döngüsü önlenir.
        DefaultErrorHandler dltErrorHandler = new DefaultErrorHandler(new FixedBackOff(0L, 0L));

        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(dltErrorHandler);
        return factory;
    }
}
