package com.eyyupcankat.ticketreservation.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * Spring Data JPA Auditing yapılandırma sınıfı.
 *
 * <p><b>Mimarideki Amacı ve Önemi:</b>
 * JPA varlıklarının yaşam döngüsünde (oluşturma ve güncelleme anlarında) denetim alanlarının
 * ({@code created_at}, {@code updated_at}, {@code created_by}, {@code last_modified_by})
 * otomatik olarak doldurulmasını tetikleyen {@link EnableJpaAuditing} mekanizmasını devreye sokar.
 *
 * <p><b>Neden Ayrı Bir Konfigürasyon Sınıfı? (Architectural Nuance):</b>
 * Bu anotasyonun doğrudan {@code @SpringBootApplication} taşıyan ana sınıfa konulması yerine
 * ayrı bir konfigürasyona taşınması, {@code @DataJpaTest} veya dilim (slice) testlerinde
 * uygulamanın tüm bağlamını ayağa kaldırma zorunluluğunu ortadan kaldırır. Böylece birim testler
 * hafif ve bağımsız kalırken, auditing gereken testlerde sadece bu konfigürasyon {@code @Import} edilebilir.
 */
@Configuration
@EnableJpaAuditing(auditorAwareRef = "auditorAware")
public class JpaAuditingConfig {
}

