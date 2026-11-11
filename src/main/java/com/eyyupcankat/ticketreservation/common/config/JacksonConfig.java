package com.eyyupcankat.ticketreservation.common.config;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Jackson JSON nesne serileştirme ve deserileştirme yapılandırma sınıfı.
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * <ul>
 *   <li><b>PostgreSQL JSONB & DTO Entegrasyonu:</b> Java nesneleri (örneğin {@code EventMetadataDto})
 *       ile JSONB sütunları arasındaki dönüşümün kayıpsız çalışmasını sağlar.</li>
 *   <li><b>Geriye Dönük Uyumluluk (Fail on Unknown Properties = false):</b> İstemci veya veritabanından
 *       beklenmeyen/yeni eklenen bir alan geldiğinde deserileştirme hatası fırlatılmasını engelleyerek
 *       şemasız JSON esnekliğini garanti altına alır.</li>
 *   <li><b>Null-Safety & Temiz Payload (NON_NULL):</b> Değeri null olan alanlar JSON çıktısına dahil
 *       edilmeyerek gereksiz payload boyutu ve ağ trafiği önlenir.</li>
 * </ul>
 */
@Configuration
public class JacksonConfig {

    @Bean
    @Primary
    public ObjectMapper objectMapper() {
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        objectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        objectMapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
        return objectMapper;
    }
}
