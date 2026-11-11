package com.eyyupcankat.ticketreservation.event.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("EventMetadataDto Jackson Serialization & Compatibility Tests")
class EventMetadataDtoTest {

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
    }

    @Test
    @DisplayName("Should serialize and deserialize EventMetadataDto accurately")
    void shouldSerializeAndDeserializeCorrectly() throws Exception {
        EventMetadataDto metadata = EventMetadataDto.builder()
                .artists(List.of("Opeth", "Katatonia"))
                .ageRestriction(18)
                .doorsOpenTime("19:30")
                .guidelines(List.of("No professional cameras"))
                .extraAttributes(Map.of("genre", "Progressive Metal"))
                .build();

        String json = objectMapper.writeValueAsString(metadata);
        assertThat(json).contains("\"artists\":[\"Opeth\",\"Katatonia\"]");
        assertThat(json).contains("\"ageRestriction\":18");
        assertThat(json).contains("\"doorsOpenTime\":\"19:30\"");

        EventMetadataDto deserialized = objectMapper.readValue(json, EventMetadataDto.class);
        assertThat(deserialized.getArtists()).containsExactly("Opeth", "Katatonia");
        assertThat(deserialized.getAgeRestriction()).isEqualTo(18);
        assertThat(deserialized.getDoorsOpenTime()).isEqualTo("19:30");
        assertThat(deserialized.getGuidelines()).containsExactly("No professional cameras");
        assertThat(deserialized.getExtraAttributes()).containsEntry("genre", "Progressive Metal");
    }

    @Test
    @DisplayName("GIVEN JSON with unknown fields WHEN deserialized THEN ignore unknown properties (Backward Compatibility)")
    void shouldIgnoreUnknownPropertiesWhenDeserializing() throws Exception {
        String jsonWithLegacyAndUnknownFields = """
                {
                  "artists": ["Iron Maiden"],
                  "ageRestriction": 16,
                  "unknownLegacyField": "unexpected_data",
                  "futureFeatureFlag": true
                }
                """;

        EventMetadataDto deserialized = objectMapper.readValue(jsonWithLegacyAndUnknownFields, EventMetadataDto.class);

        assertThat(deserialized.getArtists()).containsExactly("Iron Maiden");
        assertThat(deserialized.getAgeRestriction()).isEqualTo(16);
    }

    @Test
    @DisplayName("GIVEN null fields WHEN serialized THEN omit null properties (NON_NULL)")
    void shouldOmitNullFieldsWhenSerializing() throws Exception {
        EventMetadataDto metadata = EventMetadataDto.builder()
                .artists(List.of("Dream Theater"))
                .build();

        String json = objectMapper.writeValueAsString(metadata);

        assertThat(json).contains("\"artists\":[\"Dream Theater\"]");
        assertThat(json).doesNotContain("ageRestriction");
        assertThat(json).doesNotContain("doorsOpenTime");
        assertThat(json).doesNotContain("guidelines");
        assertThat(json).doesNotContain("extraAttributes");
    }
}

