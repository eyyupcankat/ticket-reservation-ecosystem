package com.eyyupcankat.ticketreservation.common.config;

import com.mongodb.MongoClientSettings;
import org.bson.UuidRepresentation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.mongodb.autoconfigure.MongoClientSettingsBuilderCustomizer;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("MongoConfig Unit Tests")
class MongoConfigTest {

    private final MongoConfig mongoConfig = new MongoConfig();

    @Test
    @DisplayName("mongoClientSettingsBuilderCustomizer: MongoClientSettings için UuidRepresentation.STANDARD ayarlar")
    void shouldConfigureStandardUuidRepresentation() {
        MongoClientSettingsBuilderCustomizer customizer = mongoConfig.mongoClientSettingsBuilderCustomizer();
        assertThat(customizer).isNotNull();

        MongoClientSettings.Builder builder = MongoClientSettings.builder();
        customizer.customize(builder);

        MongoClientSettings settings = builder.build();
        assertThat(settings.getUuidRepresentation()).isEqualTo(UuidRepresentation.STANDARD);
    }
}

