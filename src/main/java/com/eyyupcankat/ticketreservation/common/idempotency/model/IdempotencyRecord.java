package com.eyyupcankat.ticketreservation.common.idempotency.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Redis {@code RBucket<String>} üzerinde Jackson JSON olarak saklanan idempotency durum ve önbellek kaydı.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class IdempotencyRecord {

    private IdempotencyStatus status;

    /**
     * İstek argümanlarının SHA-256 özeti (aynı anahtarla farklı payload gönderimini engellemek için).
     */
    private String payloadHash;

    /**
     * İşlem tamamlandığında Controller metodunun döndüğü DTO'nun JSON temsili.
     */
    private String responseBodyJson;
}
