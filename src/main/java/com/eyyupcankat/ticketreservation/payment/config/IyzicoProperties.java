package com.eyyupcankat.ticketreservation.payment.config;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * {@code application.yaml} (ve ortam değişkenleri) üzerinden {@code iyzico.*} önekiyle gelen
 * ödeme geçidi ayarlarını tip güvenli (type-safe) olarak bağlayan yapılandırma sınıfıdır.
 *
 * <p><b>Mimari Rolü & Güvenlik (Fail-Secure):</b>
 * <ul>
 *   <li>API anahtarı ve gizli anahtar (secret key) gibi hassas bilgiler kesinlikle kod içinde
 *       varsayılan değer (hardcoded fallback) olarak tutulmaz; yalnızca {@code .env} / ortam
 *       değişkenlerinden okunur.</li>
 *   <li>{@link #validate()} metodu uygulama ayağa kalkarken ({@link PostConstruct}) çalışır.
 *       Eğer {@code mode == IyzicoMode.LIVE} seçilmişse ve {@code baseUrl}, {@code apiKey} veya
 *       {@code secretKey} alanlarından herhangi biri eksik/boş ise {@link IllegalStateException}
 *       fırlatarak uygulamanın güvensiz veya eksik yapılandırmayla başlamasını engeller (fail-fast).</li>
 * </ul>
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "iyzico")
public class IyzicoProperties {

    /**
     * Iyzico istemcisinin çalışma modu. Varsayılan olarak güvenli yerel geliştirme için
     * {@link IyzicoMode#MOCK} değerini alır.
     */
    private IyzicoMode mode = IyzicoMode.MOCK;

    /**
     * Iyzico REST API temel adresi (örn. {@code https://sandbox-api.iyzipay.com}).
     * {@link IyzicoMode#LIVE} modunda zorunludur.
     */
    private String baseUrl;

    /**
     * Iyzico merchant API anahtarı. {@link IyzicoMode#LIVE} modunda zorunludur.
     */
    private String apiKey;

    /**
     * Iyzico istek imzalama (HMAC-SHA256) için kullanılan gizli anahtar.
     * {@link IyzicoMode#LIVE} modunda zorunludur.
     */
    private String secretKey;

    /**
     * HTTP bağlantı kurma zaman aşımı süresi (milisaniye). Varsayılan: 3000 ms.
     */
    private int connectTimeoutMs = 3000;

    /**
     * HTTP yanıt okuma zaman aşımı süresi (milisaniye). Varsayılan: 5000 ms.
     */
    private int readTimeoutMs = 5000;

    /**
     * Uygulama başlangıcında Iyzico yapılandırma bütünlüğünü doğrular.
     *
     * <p><b>Doğrulama Akışı:</b>
     * Yalnızca {@link IyzicoMode#LIVE} modunda {@code baseUrl}, {@code apiKey} ve {@code secretKey}
     * değerlerinin boş olmaması zorunlu tutulur. {@link IyzicoMode#MOCK} modunda harici API çağrısı
     * yapılmadığı için bu alanların boş bırakılmasına izin verilir.
     *
     * @throws IllegalStateException {@code mode == LIVE} iken zorunlu kimlik veya adres bilgilerinden
     *                               biri {@code null} veya boş (blank) ise fırlatılır
     */
    @PostConstruct
    public void validate() {
        // Fail-fast & Fail-secure: Canlı modda eksik credential ile uygulamanın sessizce
        // ayağa kalkıp ilk ödeme isteğinde patlamasını önlemek için boot aşamasında kesiyoruz.
        if (mode == IyzicoMode.LIVE) {
            if (isBlank(baseUrl) || isBlank(apiKey) || isBlank(secretKey)) {
                throw new IllegalStateException(
                        "Iyzico LIVE mode requires non-blank iyzico.base-url, iyzico.api-key, and iyzico.secret-key properties.");
            }
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
