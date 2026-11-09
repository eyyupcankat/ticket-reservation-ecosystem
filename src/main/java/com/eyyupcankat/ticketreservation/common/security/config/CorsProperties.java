package com.eyyupcankat.ticketreservation.common.security.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

/**
 * CORS (Cross-Origin Resource Sharing) ortam özellikleri ve yapılandırma modeli.
 *
 * <p><b>Mimarideki Amacı ve Önemi:</b>
 * Farklı domain veya portlarda çalışan istemci uygulamalarının (Next.js, Vite/React, mobil web vb.)
 * REST API servislerine tarayıcı güvenlik politikalarına takılmadan erişebilmelerini sağlar.
 * 12-Factor App ve kurumsal güvenlik standartları gereği izinli origin adresleri kaynak koda
 * hardcode edilmez; {@code app.cors.allowed-origins} anahtarı üzerinden {@code application.yaml}
 * veya {@code CORS_ALLOWED_ORIGINS} çevre değişkeninden dinamik olarak okunur.
 *
 * <p><b>Varsayılan Davranış:</b>
 * Eğer harici bir ortam değişkeni sağlanmazsa geliştirme ortamları için varsayılan olarak
 * {@code http://localhost:3000} (Next.js) ve {@code http://localhost:5173} (Vite/React) portları aktiftir.
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "app.cors")
public class CorsProperties {

    /**
     * API'ye çapraz kaynak (cross-origin) isteği yapmasına izin verilen istemci origin adresleri listesi.
     * Değerler doğrudan application.yaml veya CORS_ALLOWED_ORIGINS çevre değişkeninden enjekte edilir.
     */
    private List<String> allowedOrigins = new ArrayList<>();
}

