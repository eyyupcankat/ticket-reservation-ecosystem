package com.eyyupcankat.ticketreservation.common.ratelimit;

import lombok.Getter;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * API uç noktaları için kademeli hız sınırlandırma (Rate Limiting) politikalarını tanımlayan enum.
 *
 * <p><b>Mimari Tasarım ve Güvenlik Yaklaşımı:</b>
 * <ul>
 *   <li><b>TIER_1_GENERAL (120 istek / 60 sn):</b> Genel okuma ({@code GET}) uçları ve güvenli varsayılan kova.</li>
 *   <li><b>TIER_2_MUTATION (10 istek / 60 sn):</b> Kritik olmayan veri değiştirme ({@code POST}, {@code PUT},
 *       {@code PATCH}, {@code DELETE}) işlemleri. Yeni eklenecek mutasyon uçlarının korumasız kalmaması için
 *       varsayılan mutasyon kovası olarak çalışır (Fail-Secure Default).</li>
 *   <li><b>TIER_3_CRITICAL (5 istek / 10 sn):</b> Kaba kuvvet (brute-force) ve finansal/kilit yarışlarına açık
 *       kimlik doğrulama, bilet satın alma/iade ve koltuk kilitleme/açma uçları.</li>
 * </ul>
 */
@Getter
public enum RateLimitTier {

    TIER_1_GENERAL(120L, 60L),
    TIER_2_MUTATION(10L, 60L),
    TIER_3_CRITICAL(5L, 10L);

    private static final Set<String> CRITICAL_EXACT_POST_PATHS = Set.of(
            "/api/v1/auth/login",
            "/api/v1/auth/register",
            "/api/v1/auth/refresh",
            "/api/v1/tickets"
    );

    private static final Pattern TICKET_REFUND_PATTERN =
            Pattern.compile("^/api/v1/tickets/[^/]+/refund$");
    private static final Pattern SEAT_LOCK_PATTERN =
            Pattern.compile("^/api/v1/seats/[^/]+/lock$");
    private static final Pattern SEAT_UNLOCK_PATTERN =
            Pattern.compile("^/api/v1/seats/[^/]+/unlock$");

    private static final Set<String> MUTATION_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    /**
     * Pencere başına izin verilen maksimum istek sayısı (Token Bucket kapasitesi).
     */
    private final long capacity;

    /**
     * Kota yenilenme penceresi (saniye cinsinden).
     */
    private final long windowSeconds;

    RateLimitTier(long capacity, long windowSeconds) {
        this.capacity = capacity;
        this.windowSeconds = windowSeconds;
    }

    /**
     * HTTP metodu ve istek URI'sine göre deterministik olarak uygun {@link RateLimitTier} kademesini belirler.
     *
     * <p><b>Çalışma Akışı:</b>
     * <ol>
     *   <li>{@code POST} istekleri kritik auth, bilet ve koltuk kilit uçlarıyla eşleşiyorsa {@link #TIER_3_CRITICAL} döner.</li>
     *   <li>Diğer tüm mutasyon metotları ({@code POST}, {@code PUT}, {@code PATCH}, {@code DELETE}) {@link #TIER_2_MUTATION} döner.</li>
     *   <li>{@code GET} ve diğer güvenli istekler {@link #TIER_1_GENERAL} kovasına yönlendirilir.</li>
     * </ol>
     *
     * @param httpMethod HTTP metot adı (örn. {@code GET}, {@code POST}).
     * @param requestUri İstek yolu (örn. {@code /api/v1/auth/login}).
     * @return İstek için uygulanacak {@link RateLimitTier}.
     */
    public static RateLimitTier resolve(String httpMethod, String requestUri) {
        if (httpMethod == null || httpMethod.isBlank()) {
            return TIER_1_GENERAL;
        }

        String normalizedMethod = httpMethod.trim().toUpperCase(Locale.ROOT);
        String normalizedUri = normalizeUri(requestUri);

        if ("POST".equals(normalizedMethod) && isCriticalPostPath(normalizedUri)) {
            return TIER_3_CRITICAL;
        }

        if (MUTATION_METHODS.contains(normalizedMethod)) {
            return TIER_2_MUTATION;
        }

        return TIER_1_GENERAL;
    }

    private static boolean isCriticalPostPath(String uri) {
        if (uri == null || uri.isEmpty()) {
            return false;
        }
        return CRITICAL_EXACT_POST_PATHS.contains(uri)
                || TICKET_REFUND_PATTERN.matcher(uri).matches()
                || SEAT_LOCK_PATTERN.matcher(uri).matches()
                || SEAT_UNLOCK_PATTERN.matcher(uri).matches();
    }

    private static String normalizeUri(String requestUri) {
        if (requestUri == null) {
            return null;
        }
        String trimmed = requestUri.trim();
        if (trimmed.length() > 1 && trimmed.endsWith("/")) {
            return trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
