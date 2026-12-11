package com.eyyupcankat.ticketreservation.payment.config;

import com.eyyupcankat.ticketreservation.payment.exception.PaymentGatewayException;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentRejectedException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Ödeme geçidi (Iyzico) dış çağrıları için Resilience4j {@link CircuitBreaker} ve {@link Retry}
 * bileşenlerini programatik olarak tanımlayan Spring yapılandırma sınıfıdır.
 *
 * <p><b>Neden Spring Boot Starter / AOP Yerine Programatik Bean Tanımı?</b>
 * Spring Boot 4.1.0 ekosisteminde Resilience4j'nin eski Spring Boot 3 AOP starter'ları ile
 * otomatik yapılandırma uyumsuzlukları yaşanabildiğinden, doğrudan çekirdek
 * {@code resilience4j-circuitbreaker} ve {@code resilience4j-retry} kütüphaneleri kullanılarak
 * açık, test edilebilir ve sürüm bağımsız Spring bean'leri oluşturulmuştur.
 *
 * <p><b>Dayanıklılık (Resilience) Stratejisi:</b>
 * <ul>
 *   <li><b>Circuit Breaker ({@value #IYZICO_PAYMENT_RESILIENCE_NAME}):</b> Son 10 çağrılık
 *       kayan pencerede (en az 5 çağrı sonrası) {@link PaymentGatewayException} hata oranı %50'yi
 *       aşarsa devre 30 saniyeliğine {@code OPEN} durumuna geçer; ardından {@code HALF_OPEN}
 *       durumunda 3 deneme çağrısıyla sağlık kontrolü yapılır. {@link PaymentRejectedException}
 *       iş kuralı reddi olduğu için yok sayılır.</li>
 *   <li><b>Retry ({@value #IYZICO_PAYMENT_RESILIENCE_NAME}):</b> Geçici altyapı hatalarında
 *       ({@link PaymentGatewayException}) 200 ms bekleme aralığıyla toplam 3 deneme yapılır.
 *       İş kuralı redleri ({@link PaymentRejectedException}) ve açık devre kesici hataları
 *       ({@link CallNotPermittedException}) yeniden denenmez.</li>
 * </ul>
 */
@Configuration
public class ResilienceConfig {

    /**
     * Iyzico ödeme çağrıları için kullanılan CircuitBreaker ve Retry örneklerinin ortak kayıt adı.
     */
    public static final String IYZICO_PAYMENT_RESILIENCE_NAME = "iyzicoPayment";

    /**
     * Iyzico alt üye işyeri (Sub-Merchant KYC) kayıt çağrıları için kullanılan
     * CircuitBreaker ve Retry örneklerinin ortak kayıt adı.
     *
     * <p><b>Neden Ayrı Bir Resilience Örneği?</b>
     * Hata izolasyonu (bulkhead) sağlamak için ödeme tahsilat ({@code iyzicoPayment}) ve
     * organizatör KYC ({@code iyzicoSubMerchant}) devre kesicileri birbirinden ayrılmıştır.
     * Böylece KYC uç noktasındaki olası bir kesinti bilet satış ödemelerini durdurmaz.
     */
    public static final String IYZICO_SUB_MERCHANT_RESILIENCE_NAME = "iyzicoSubMerchant";

    /**
     * Uygulama genelindeki {@link CircuitBreaker} örneklerini yöneten merkezi kayıt defterini
     * (registry) oluşturur.
     *
     * @return Varsayılan yapılandırmalı {@link CircuitBreakerRegistry} bean'i
     */
    @Bean
    public CircuitBreakerRegistry circuitBreakerRegistry() {
        return CircuitBreakerRegistry.ofDefaults();
    }

    /**
     * Uygulama genelindeki {@link Retry} örneklerini yöneten merkezi kayıt defterini (registry)
     * oluşturur.
     *
     * @return Varsayılan yapılandırmalı {@link RetryRegistry} bean'i
     */
    @Bean
    public RetryRegistry retryRegistry() {
        return RetryRegistry.ofDefaults();
    }

    /**
     * Iyzico ödeme geçidi çağrılarını koruyan {@link CircuitBreaker} bean'ini oluşturur ve
     * {@link CircuitBreakerRegistry} içerisine {@value #IYZICO_PAYMENT_RESILIENCE_NAME} adıyla kaydeder.
     *
     * <p><b>Hata Sınıflandırması:</b>
     * Yalnızca {@link PaymentGatewayException} başarısızlık olarak sayılır; kullanıcı/kart kaynaklı
     * {@link PaymentRejectedException} istisnaları yok sayılarak gereksiz devre açılması önlenir.
     *
     * @param circuitBreakerRegistry Devre kesicinin kaydedileceği merkezi kayıt defteri
     * @return Iyzico ödeme çağrıları için yapılandırılmış {@link CircuitBreaker} örneği
     */
    @Bean
    public CircuitBreaker iyzicoPaymentCircuitBreaker(CircuitBreakerRegistry circuitBreakerRegistry) {
        return circuitBreakerRegistry.circuitBreaker(
                IYZICO_PAYMENT_RESILIENCE_NAME, buildIyzicoCircuitBreakerConfig());
    }

    /**
     * Iyzico alt üye işyeri (Sub-Merchant KYC) çağrılarını koruyan {@link CircuitBreaker} bean'ini
     * oluşturur ve {@link CircuitBreakerRegistry} içerisine {@value #IYZICO_SUB_MERCHANT_RESILIENCE_NAME}
     * adıyla kaydeder.
     *
     * <p>Ödeme devre kesicisiyle aynı eşik değerlerini kullanır; ancak ayrı bir kayıt adı
     * sayesinde KYC kesintileri ödeme tahsilat devresini tetiklemez.
     *
     * @param circuitBreakerRegistry Devre kesicinin kaydedileceği merkezi kayıt defteri
     * @return Iyzico alt üye işyeri çağrıları için yapılandırılmış {@link CircuitBreaker} örneği
     */
    @Bean
    public CircuitBreaker iyzicoSubMerchantCircuitBreaker(CircuitBreakerRegistry circuitBreakerRegistry) {
        return circuitBreakerRegistry.circuitBreaker(
                IYZICO_SUB_MERCHANT_RESILIENCE_NAME, buildIyzicoCircuitBreakerConfig());
    }

    /**
     * Iyzico ödeme geçidi çağrılarında geçici hataları telafi eden {@link Retry} bean'ini oluşturur
     * ve {@link RetryRegistry} içerisine {@value #IYZICO_PAYMENT_RESILIENCE_NAME} adıyla kaydeder.
     *
     * <p><b>Önemli Mimari Not:</b>
     * {@link CallNotPermittedException} yok sayılan istisnalar arasındadır; böylece devre kesici
     * {@code OPEN} durumundayken Retry mekanizması boşa bekleme ve tekrar deneme yapmadan isteği
     * anında fail-fast olarak sonlandırır.
     *
     * @param retryRegistry Yeniden deneme politikasının kaydedileceği merkezi kayıt defteri
     * @return Iyzico ödeme çağrıları için yapılandırılmış {@link Retry} örneği
     */
    @Bean
    public Retry iyzicoPaymentRetry(RetryRegistry retryRegistry) {
        return retryRegistry.retry(
                IYZICO_PAYMENT_RESILIENCE_NAME, buildIyzicoRetryConfig());
    }

    /**
     * Iyzico alt üye işyeri (Sub-Merchant KYC) çağrılarında geçici ağ/sunucu hatalarını
     * telafi eden {@link Retry} bean'ini oluşturur ve {@link RetryRegistry} içerisine
     * {@value #IYZICO_SUB_MERCHANT_RESILIENCE_NAME} adıyla kaydeder.
     *
     * @param retryRegistry Yeniden deneme politikasının kaydedileceği merkezi kayıt defteri
     * @return Iyzico alt üye işyeri çağrıları için yapılandırılmış {@link Retry} örneği
     */
    @Bean
    public Retry iyzicoSubMerchantRetry(RetryRegistry retryRegistry) {
        return retryRegistry.retry(
                IYZICO_SUB_MERCHANT_RESILIENCE_NAME, buildIyzicoRetryConfig());
    }

    private CircuitBreakerConfig buildIyzicoCircuitBreakerConfig() {
        return CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50f)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(3)
                // Yalnızca geçici ağ/sunucu arızalarını hata oranına dahil et; iş kuralı redlerini yok say.
                .recordExceptions(PaymentGatewayException.class)
                .ignoreExceptions(PaymentRejectedException.class)
                .build();
    }

    private RetryConfig buildIyzicoRetryConfig() {
        return RetryConfig.custom()
                .maxAttempts(3)
                .waitDuration(Duration.ofMillis(200))
                // Yalnızca geçici altyapı hatalarını yeniden dene; iş kuralı reddini veya OPEN devre hatasını deneme.
                .retryExceptions(PaymentGatewayException.class)
                .ignoreExceptions(PaymentRejectedException.class, CallNotPermittedException.class)
                .build();
    }
}
