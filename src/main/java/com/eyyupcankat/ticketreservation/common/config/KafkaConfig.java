package com.eyyupcankat.ticketreservation.common.config;

import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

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
}
