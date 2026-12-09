package com.eyyupcankat.ticketreservation.common.security.blacklist;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.Locale;

/**
 * {@link TokenBlacklistService} arayüzünün Redisson tabanlı dağıtık Redis implementasyonu.
 *
 * <p><b>Redis Anahtar Tasarımı:</b>
 * <ul>
 *   <li>{@code blacklist:token:{jti}} → Tekil Access veya Refresh token iptali (TTL = kalan token ömrü).</li>
 *   <li>{@code blacklist:user:{email}:revoked_before} → Kullanıcı bazlı global iptal zaman damgası
 *       (epoch saniye, TTL = Refresh Token ömrü).</li>
 * </ul>
 *
 * <p><b>Codec Güvenliği:</b> Tüm değerler Redisson {@code RBucket<String>} üzerinden düz metin olarak
 * saklanır; böylece farklı serileştirme codec'lerinden kaynaklanabilecek uyumsuzluklar önlenir.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RedisTokenBlacklistServiceImpl implements TokenBlacklistService {

    private static final String TOKEN_BLACKLIST_PREFIX = "blacklist:token:";
    private static final String USER_REVOKED_BEFORE_PREFIX = "blacklist:user:";
    private static final String USER_REVOKED_BEFORE_SUFFIX = ":revoked_before";
    private static final String REVOKED_MARKER = "revoked";

    private final RedissonClient redissonClient;

    /**
     * {@inheritDoc}
     *
     * <p>Kalan ömrü {@code <= 0} olan token zaten süresi dolmuş sayıldığı için Redis'e gereksiz
     * yazma yapılmaz; yalnızca pozitif TTL değerleri için kara liste kaydı açılır.
     */
    @Override
    public void blacklistToken(String jti, long ttlMs) {
        if (!StringUtils.hasText(jti)) {
            throw new BaseException(MessageType.INVALID_TOKEN, "Token jti cannot be null or blank");
        }
        if (ttlMs <= 0) {
            log.debug("Skipping blacklist write for already-expired token [jti={}]", jti);
            return;
        }

        RBucket<String> bucket = redissonClient.getBucket(TOKEN_BLACKLIST_PREFIX + jti);
        bucket.set(REVOKED_MARKER, Duration.ofMillis(ttlMs));
        log.info("Token [jti={}] blacklisted for {} ms", jti, ttlMs);
    }

    /**
     * {@inheritDoc}
     *
     * <p>E-posta adresi {@code trim().toLowerCase(Locale.ROOT)} ile normalize edilerek büyük/küçük
     * harf farkından doğabilecek anahtar kaçakları engellenir.
     */
    @Override
    public void revokeAllUserTokensBefore(String email, long revokedBeforeEpochSecond, long ttlMs) {
        if (!StringUtils.hasText(email)) {
            throw new BaseException(MessageType.INVALID_TOKEN, "User email cannot be null or blank");
        }
        if (ttlMs <= 0) {
            return;
        }

        String normalizedEmail = normalizeEmail(email);
        String key = buildUserRevokedBeforeKey(normalizedEmail);
        RBucket<String> bucket = redissonClient.getBucket(key);
        bucket.set(String.valueOf(revokedBeforeEpochSecond), Duration.ofMillis(ttlMs));
        log.info("All tokens issued before epochSecond=[{}] revoked for user [{}] (TTL={} ms)",
                revokedBeforeEpochSecond, normalizedEmail, ttlMs);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isTokenBlacklisted(String jti) {
        if (!StringUtils.hasText(jti)) {
            throw new BaseException(MessageType.INVALID_TOKEN, "Token jti cannot be null or blank");
        }
        RBucket<String> bucket = redissonClient.getBucket(TOKEN_BLACKLIST_PREFIX + jti);
        return bucket.isExists();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isTokenRevokedForUser(String email, long issuedAtEpochSecond) {
        if (!StringUtils.hasText(email)) {
            throw new BaseException(MessageType.INVALID_TOKEN, "User email cannot be null or blank");
        }

        String normalizedEmail = normalizeEmail(email);
        RBucket<String> bucket = redissonClient.getBucket(buildUserRevokedBeforeKey(normalizedEmail));
        String value = bucket.get();
        if (!StringUtils.hasText(value)) {
            return false;
        }

        long revokedBeforeEpochSecond;
        try {
            revokedBeforeEpochSecond = Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            // Bozuk/beklenmeyen Redis verisinde sessizce izin vermek yerine fail-secure reddet
            log.error("Corrupted revoked_before value [{}] for user [{}], failing closed", value, normalizedEmail);
            throw new BaseException(MessageType.TOKEN_REVOKED);
        }

        // JWT 'iat' claim'i saniye çözünürlüğünde olduğu için katı küçüktür (<) kullanılır;
        // '<=' kullanılsaydı aynı saniye içinde yeniden login olan taze token yanlışlıkla reddedilirdi.
        // Aynı saniyedeki eski token ise kendi jti'si üzerinden blacklist:token:{jti} ile yakalanır.
        return issuedAtEpochSecond < revokedBeforeEpochSecond;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isTokenRevoked(String jti, String email, long issuedAtEpochSecond) {
        return isTokenBlacklisted(jti) || isTokenRevokedForUser(email, issuedAtEpochSecond);
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private String buildUserRevokedBeforeKey(String normalizedEmail) {
        return USER_REVOKED_BEFORE_PREFIX + normalizedEmail + USER_REVOKED_BEFORE_SUFFIX;
    }
}
