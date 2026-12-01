package com.eyyupcankat.ticketreservation.common.idempotency.model;

/**
 * Redis üzerindeki idempotency kaydının yaşam döngüsü durumlarını temsil eder.
 */
public enum IdempotencyStatus {
    /**
     * İstek şu anda sunucu tarafından işlenmektedir (eşzamanlı çift tıklama koruması).
     */
    PROCESSING,

    /**
     * İstek başarıyla tamamlanmıştır ve yanıt önbelleğe alınmıştır (Replay koruması).
     */
    COMPLETED
}
