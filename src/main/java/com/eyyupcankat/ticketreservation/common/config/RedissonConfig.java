package com.eyyupcankat.ticketreservation.common.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Dağıtık Kilit (Distributed Lock) ve In-Memory veri yönetimi altyapısını sağlayan Redisson istemci yapılandırması.
 *
 * <p><b>Mimari Prensipler ve Tasarım Kararları:</b>
 * <ul>
 *   <li><b>JVM Sınırlarını Aşan Eşzamanlılık Koruması:</b> Klasik {@code synchronized} veya Java yerel
 *       {@code ReentrantLock} sınıfları yalnızca tek bir JVM örneği içinde çalışır. Kubernetes pod'ları veya
 *       birden fazla sunucunun çalıştığı dağıtık ortamlarda çift rezervasyonu (Double-Booking) engellemek için
 *       küme genelinde tekil ve paylaşımlı kilit motoru olarak Redis (Redisson) kullanılır.</li>
 *   <li><b>Fail-Secure Bağlantı Parametreleri:</b> Geçici ağ dalgalanmalarına karşı 3 kez yeniden deneme
 *       ({@code retryAttempts = 3}) ve 1.5 saniyelik bekleme aralığı ({@code retryInterval = 1500ms}) ile
 *       dayanıklı (resilient) bir bağlantı havuzu kurgulanmıştır.</li>
 *   <li><b>Kaynak Temizliği (Lifecycle Management):</b> Spring ApplicationContext kapanırken açık Redis bağlantılarının
 *       ve netty thread havuzlarının güvenle kapatılması için bean düzeyinde {@code destroyMethod = "shutdown"} işletilir.</li>
 * </ul>
 */
@Configuration
public class RedissonConfig {

    @Value("${spring.data.redis.host:localhost}")
    private String redisHost;

    @Value("${spring.data.redis.port:6379}")
    private int redisPort;

    @Value("${spring.data.redis.password:}")
    private String redisPassword;

    /**
     * RedissonClient Spring Bean tanımı.
     *
     * <p>Single-node Redis yapılandırması oluşturur. Şifre alanı boş bırakılmadığı takdirde
     * (prod/staging ortamları) kimlik doğrulamayı otomatik olarak devreye alır.
     *
     * @return Yapılandırılmış ve kullanıma hazır {@link RedissonClient} nesnesi.
     */
    @Bean(destroyMethod = "shutdown")
    public RedissonClient redissonClient() {
        Config config = new Config();
        String redisAddress = "redis://" + redisHost + ":" + redisPort;

        SingleServerConfig serverConfig = config.useSingleServer()
                .setAddress(redisAddress)
                .setConnectTimeout(5000)
                .setTimeout(3000)
                .setRetryAttempts(3)
                .setRetryInterval(1500);

        // Prodüksiyon veya kimlik doğrulamalı ortamlarda Redis şifresini bağlama
        if (redisPassword != null && !redisPassword.isBlank()) {
            serverConfig.setPassword(redisPassword);
        }

        return Redisson.create(config);
    }
}
