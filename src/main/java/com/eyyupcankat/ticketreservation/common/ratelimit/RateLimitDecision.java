package com.eyyupcankat.ticketreservation.common.ratelimit;

/**
 * Hız sınırlandırma (Rate Limiting) kontrolünün değişmez (immutable) karar sonucu.
 *
 * <p>Bu kayıt (record), bir isteğin kotayı aşıp aşmadığını, aştıysa istemcinin kaç saniye sonra
 * tekrar denemesi gerektiğini ({@code X-Rate-Limit-Retry-After-Seconds}) ve hangi kademe
 * ({@link RateLimitTier}) üzerinden değerlendirildiğini taşır.
 *
 * @param allowed           İsteğe izin verilip verilmediği ({@code true} = izinli, {@code false} = kota aşıldı).
 * @param retryAfterSeconds Kota aşıldığında istemcinin beklemesi gereken süre (saniye); izinli isteklerde {@code 0}.
 * @param tier              İsteğin tabi tutulduğu hız sınırlandırma kademesi.
 */
public record RateLimitDecision(
        boolean allowed,
        long retryAfterSeconds,
        RateLimitTier tier
) {

    /**
     * İsteğin kota dahilinde kabul edildiğini belirten {@link RateLimitDecision} üretir.
     *
     * @param tier Değerlendirilen kademe.
     * @return İzin verilmiş karar nesnesi ({@code retryAfterSeconds = 0}).
     */
    public static RateLimitDecision permit(RateLimitTier tier) {
        return new RateLimitDecision(true, 0L, tier);
    }

    /**
     * Kotanın aşıldığını ve isteğin reddedildiğini belirten {@link RateLimitDecision} üretir.
     *
     * @param tier              Değerlendirilen kademe.
     * @param retryAfterSeconds İstemcinin tekrar denemeden önce beklemesi gereken süre (en az 1 saniye).
     * @return Reddedilmiş karar nesnesi.
     */
    public static RateLimitDecision deny(RateLimitTier tier, long retryAfterSeconds) {
        return new RateLimitDecision(false, Math.max(1L, retryAfterSeconds), tier);
    }
}
