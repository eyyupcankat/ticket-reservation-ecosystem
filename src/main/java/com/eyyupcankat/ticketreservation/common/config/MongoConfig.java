package com.eyyupcankat.ticketreservation.common.config;

import org.bson.UuidRepresentation;
import org.springframework.boot.mongodb.autoconfigure.MongoClientSettingsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MongoDB konfigürasyon sınıfı.
 *
 * <p>Spring Data MongoDB ve BSON sürücüsünün {@link java.util.UUID} alanlarını
 * (örn: {@link com.eyyupcankat.ticketreservation.venue.entity.MongoVenueSeatMap#getVenueId()})
 * modern RFC 4122 standart ikili formatında (Standard UUID Subtype 4) kaydetmesini garanti eder.
 */
@Configuration
public class MongoConfig {

    @Bean
    public MongoClientSettingsBuilderCustomizer mongoClientSettingsBuilderCustomizer() {
        return clientSettingsBuilder -> clientSettingsBuilder.uuidRepresentation(UuidRepresentation.STANDARD);
    }
}

