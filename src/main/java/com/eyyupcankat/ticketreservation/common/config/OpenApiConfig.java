package com.eyyupcankat.ticketreservation.common.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Enterprise OpenAPI 3.0 / Swagger dokümantasyon konfigürasyon sınıfı.
 *
 * <p>Mimari Özellikler:
 * - API künye bilgileri: Başlık, versiyon, açıklama, geliştirici iletişim ve lisans.
 * - Aşama 3 (Security & JWT) için hazır Bearer Token Security Scheme tanımı.
 * - Çoklu ortam desteği için sunucu (Server) URL konfigürasyonu.
 */
@Configuration
public class OpenApiConfig {

    public static final String SECURITY_SCHEME_NAME = "bearerAuth";

    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("High-Concurrency Ticket Reservation Ecosystem API")
                        .version("v1.0")
                        .description("Enterprise-grade RESTful API documentation for Ticket Reservation System. " +
                                "Covers Users, Venues, MongoDB Seat Maps, Events, Seats (with high-performance JDBC Bulk generation), and Tickets.")
                        .contact(new Contact()
                                .name("Eyyup Cankat")
                                .email("developer@ticketreservation.com")
                                .url("https://github.com/eyyupcankat/ticket-reservation-ecosystem"))
                        .license(new License()
                                .name("Apache 2.0")
                                .url("https://www.apache.org/licenses/LICENSE-2.0.html")))
                .servers(List.of(
                        new Server().url("http://localhost:8080").description("Local Development Server")
                ))
                .components(new Components()
                        .addSecuritySchemes(SECURITY_SCHEME_NAME,
                                new SecurityScheme()
                                        .name(SECURITY_SCHEME_NAME)
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer")
                                        .bearerFormat("JWT")
                                        .description("Enter JWT Bearer token to authorize requests.")))
                .addSecurityItem(new SecurityRequirement().addList(SECURITY_SCHEME_NAME));
    }
}

