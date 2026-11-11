package com.eyyupcankat.ticketreservation.event.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * PostgreSQL JSONB sütunu (event_details) üzerinde dinamik etkinlik meta verilerini
 * modelleyen veri transfer ve persistence nesnesi.
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * <ul>
 *   <li><b>Şemasız Esneklik (Schema-less Agility):</b> Farklı etkinlik türleri (konser, tiyatro, spor müsabakası, konferans)
 *       birbirinden çok farklı detaylara ihtiyaç duyar. Her yeni özellik için ilişkisel tabloya (RDBMS) yeni sütun eklemek
 *       yerine PostgreSQL'in güçlü JSONB desteği kullanılır.</li>
 *   <li><b>Hibernate 6 Native JSON Mapping:</b> {@code @JdbcTypeCode(SqlTypes.JSON)} ile Hibernate 6 ve Jackson
 *       sayesinde JSON metni ile Java nesnesi arasında kayıpsız ve tip-güvenli çift yönlü dönüşüm sağlanır.</li>
 *   <li><b>Null-Safety ve Geriye Dönük Uyumluluk:</b> {@link JsonIgnoreProperties#ignoreUnknown()} ile bilinmeyen
 *       alanlar tolere edilir; {@link JsonInclude.Include#NON_NULL} ile boş alanlar JSON'a fazladan yazılmaz.</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "PostgreSQL JSONB dinamik etkinlik meta veri modeli")
public class EventMetadataDto implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "Etkinlikte sahne alacak sanatçılar / konuşmacılar listesi", example = "[\"Metallica\", \"Gojira\"]")
    private List<String> artists;

    @Schema(description = "Etkinlik için yaş sınırı (Örn: 18)", example = "18")
    private Integer ageRestriction;

    @Schema(description = "Kapı açılış saati (Örn: 19:00)", example = "19:00")
    private String doorsOpenTime;

    @Schema(description = "Etkinlik katılım ve güvenlik kuralları listesi", example = "[\"Profesyonel kamera sokulamaz\", \"Dışarıdan yiyecek-içecek getirilemez\"]")
    private List<String> guidelines;

    @Schema(description = "Etkinlik tipine özel ek dinamik alanlar (Key-Value)", example = "{\"dressCode\": \"Casual\", \"vipLoungeAvailable\": true}")
    private Map<String, Object> extraAttributes;
}

