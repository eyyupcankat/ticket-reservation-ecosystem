package com.eyyupcankat.ticketreservation.common.security.jwt;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SecurityException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

/**
 * Enterprise JWT (Access Token & Refresh Token) yönetim ve doğrulama motoru.
 *
 * <p><b>Mimari Prensipler ve Tasarım Kararları:</b>
 * <ul>
 *   <li><b>Tek Sorumluluk İlkesi (SRP):</b> Token üretimi, kriptografik imza doğrulaması,
 *       süre kontrolü ve payload (Claims) çözümlemesinden sorumludur.</li>
 *   <li><b>Çift Token Stratejisi (Dual Token Pattern):</b>
 *       <ul>
 *         <li><b>Access Token:</b> 15 dakika ömürlü, her istekte {@code Authorization: Bearer} ile iletilen yetki anahtarı.</li>
 *         <li><b>Refresh Token:</b> 7 gün ömürlü, yalnızca süresi biten Access Token'ı yenilemek için kullanılan uzun ömürlü anahtar.</li>
 *       </ul>
 *   </li>
 *   <li><b>Token Tipi Ayrımı (Type-Safety):</b> Access Token ile Refresh Token birbirinin yerine kullanılamaz;
 *       Refresh Token doğrulamasında {@code type == "REFRESH"} kontrolü zorunludur.</li>
 *   <li><b>Fail-Secure (Varsayılan Olarak Güvenli):</b> Rolü eksik veya geçersiz olan kullanıcılara
 *       kesinlikle varsayılan rol atanmaz; doğrudan {@link BaseException} fırlatılır.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtTokenProvider {

    private static final String CLAIM_ROLE = "role";
    private static final String CLAIM_TOKEN_TYPE = "type";
    private static final String TOKEN_TYPE_ACCESS = "ACCESS";
    private static final String TOKEN_TYPE_REFRESH = "REFRESH";

    private final JwtProperties jwtProperties;

    /**
     * application.yaml / .env üzerinden gelen gizli anahtarı HMAC-SHA standardına uygun
     * bir {@link SecretKey} nesnesine dönüştürür.
     */
    private SecretKey getSigningKey() {
        byte[] keyBytes;
        try {
            keyBytes = Decoders.BASE64.decode(jwtProperties.getSecretKey());
        } catch (Exception e) {
            keyBytes = jwtProperties.getSecretKey().getBytes(StandardCharsets.UTF_8);
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }

    /**
     * 15 dakika geçerli standart bir JWT Access Token üretir.
     *
     * @param email Kullanıcı e-postası (Subject)
     * @param role  Kullanıcı rolü (Claim)
     * @return İmzalanmış JWT Access Token metni
     */
    public String generateAccessToken(String email, Role role) {
        if (!StringUtils.hasText(email) || role == null) {
            log.error("Access Token creation failed: email or role is missing (email: {}, role: {})", email, role);
            throw new BaseException(MessageType.AUTHENTICATION_ROLE_NOT_FOUND);
        }

        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + jwtProperties.getExpirationMs());

        return Jwts.builder()
                .subject(email)
                .claim(CLAIM_ROLE, role.name())
                .claim(CLAIM_TOKEN_TYPE, TOKEN_TYPE_ACCESS)
                .id(UUID.randomUUID().toString())
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(getSigningKey())
                .compact();
    }

    /**
     * Geriye uyumluluk adına {@link #generateAccessToken(String, Role)} çağrısı yapar.
     */
    public String generateToken(String email, Role role) {
        return generateAccessToken(email, role);
    }

    /**
     * Spring Security {@link Authentication} nesnesinden kimlik ve rol bilgilerini ayıklayarak
     * Access Token üretir.
     *
     * @param authentication Doğrulanmış oturum nesnesi
     * @return İmzalanmış JWT Access Token metni
     */
    public String generateAccessToken(Authentication authentication) {
        if (authentication == null || !StringUtils.hasText(authentication.getName())) {
            throw new BaseException(MessageType.UNAUTHORIZED);
        }

        String email = authentication.getName();

        String roleName = authentication.getAuthorities().stream()
                .findFirst()
                .map(GrantedAuthority::getAuthority)
                .map(auth -> auth.startsWith("ROLE_") ? auth.substring(5) : auth)
                .orElseThrow(() -> {
                    log.error("Security violation: Authentication for [{}] contains no assigned role", email);
                    return new BaseException(MessageType.AUTHENTICATION_ROLE_NOT_FOUND);
                });

        Role role;
        try {
            role = Role.valueOf(roleName);
        } catch (IllegalArgumentException e) {
            log.error("Security violation: Invalid role name [{}] for user [{}]", roleName, email);
            throw new BaseException(MessageType.AUTHENTICATION_ROLE_NOT_FOUND);
        }

        return generateAccessToken(email, role);
    }

    /**
     * Geriye uyumluluk adına {@link #generateAccessToken(Authentication)} çağrısı yapar.
     */
    public String generateToken(Authentication authentication) {
        return generateAccessToken(authentication);
    }

    /**
     * Uzun ömürlü (7 gün) bir JWT Refresh Token üretir.
     *
     * <p>Refresh Token içinde kullanıcının rolü yer almaz (Privilege Separation); yalnızca kullanıcı
     * kimliği (Subject), token tipi (type = REFRESH) ve benzersiz ID (jti) bulunur.
     *
     * @param email Kullanıcı e-posta adresi
     * @return İmzalanmış JWT Refresh Token metni
     */
    public String generateRefreshToken(String email) {
        if (!StringUtils.hasText(email)) {
            log.error("Refresh Token creation failed: email is null or blank");
            throw new BaseException(MessageType.UNAUTHORIZED);
        }

        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + jwtProperties.getRefreshExpirationMs());

        return Jwts.builder()
                .subject(email)
                .claim(CLAIM_TOKEN_TYPE, TOKEN_TYPE_REFRESH)
                .id(UUID.randomUUID().toString())
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(getSigningKey())
                .compact();
    }

    /**
     * JWT Token'ın imzasını doğrular ve içindeki <b>Claims (Beyanlar)</b> gövdesini döner.
     */
    public Claims getClaimsFromToken(String token) {
        return Jwts.parser()
                .verifyWith(getSigningKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    /**
     * Token payload'ından kullanıcı e-posta adresini (Subject) okur.
     */
    public String getEmailFromToken(String token) {
        return getClaimsFromToken(token).getSubject();
    }

    /**
     * Token payload'ındaki 'role' claim'ini okur ve {@link Role} enum'ına dönüştürür.
     */
    public Role getRoleFromToken(String token) {
        String roleStr = getClaimsFromToken(token).get(CLAIM_ROLE, String.class);
        if (!StringUtils.hasText(roleStr)) {
            throw new BaseException(MessageType.AUTHENTICATION_ROLE_NOT_FOUND);
        }
        return Role.valueOf(roleStr);
    }

    /**
     * Token'ın kriptografik imzasını, geçerlilik süresini ve zorunlu güvenlik beyanlarını
     * ({@code jti} ve {@code iat}) fail-secure olarak doğrular.
     */
    public void validateTokenOrThrow(String token) {
        if (!StringUtils.hasText(token)) {
            log.warn("JWT validation failed: Token is null, empty or blank");
            throw new BaseException(MessageType.INVALID_TOKEN, "Token is missing or empty");
        }
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(getSigningKey())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            if (!StringUtils.hasText(claims.getId())) {
                log.warn("JWT validation failed: Missing required 'jti' claim");
                throw new BaseException(MessageType.INVALID_TOKEN, "Token is missing required jti claim");
            }
            if (claims.getIssuedAt() == null) {
                log.warn("JWT validation failed: Missing required 'iat' claim");
                throw new BaseException(MessageType.INVALID_TOKEN, "Token is missing required iat claim");
            }
        } catch (ExpiredJwtException e) {
            log.warn("JWT token expired: {}", e.getMessage());
            throw new BaseException(MessageType.TOKEN_EXPIRED);
        } catch (SecurityException | MalformedJwtException e) {
            log.warn("Invalid JWT cryptographic signature or structure: {}", e.getMessage());
            throw new BaseException(MessageType.INVALID_TOKEN, "Invalid signature or malformed token");
        } catch (UnsupportedJwtException e) {
            log.warn("Unsupported JWT format: {}", e.getMessage());
            throw new BaseException(MessageType.INVALID_TOKEN, "Unsupported token format");
        } catch (IllegalArgumentException e) {
            log.warn("JWT claims argument invalid: {}", e.getMessage());
            throw new BaseException(MessageType.INVALID_TOKEN, "Empty or invalid claims");
        }
    }

    /**
     * Access Token'ın imzasını, süresini ve tipini ({@code type = ACCESS}) doğrular.
     *
     * @param accessToken Doğrulanacak Access Token metni
     * @throws BaseException Token geçersiz, süresi dolmuş veya ACCESS tipinde değilse
     */
    public void validateAccessTokenOrThrow(String accessToken) {
        validateTokenOrThrow(accessToken);

        Claims claims = getClaimsFromToken(accessToken);
        String tokenType = claims.get(CLAIM_TOKEN_TYPE, String.class);

        if (!TOKEN_TYPE_ACCESS.equals(tokenType)) {
            log.error("Token type mismatch: expected ACCESS but got [{}]", tokenType);
            throw new BaseException(MessageType.INVALID_TOKEN, "Provided token is not a valid access token");
        }
    }

    /**
     * Token payload'ından benzersiz JWT ID ({@code jti}) değerini okur.
     *
     * @param token Geçerli JWT metni
     * @return Token'ın {@code jti} kimliği
     */
    public String getJtiFromToken(String token) {
        String jti = getClaimsFromToken(token).getId();
        if (!StringUtils.hasText(jti)) {
            throw new BaseException(MessageType.INVALID_TOKEN, "Token is missing required jti claim");
        }
        return jti;
    }

    /**
     * Token payload'ındaki {@code iat} (Issued-At) zamanını epoch saniye cinsinden döner.
     *
     * @param token Geçerli JWT metni
     * @return Üretim zamanı (epoch saniye)
     */
    public long getIssuedAtEpochSecondFromToken(String token) {
        Date issuedAt = getClaimsFromToken(token).getIssuedAt();
        if (issuedAt == null) {
            throw new BaseException(MessageType.INVALID_TOKEN, "Token is missing required iat claim");
        }
        return issuedAt.toInstant().getEpochSecond();
    }

    /**
     * Token'ın mevcut andan itibaren kalan geçerlilik süresini milisaniye cinsinden hesaplar.
     * Süresi dolmuşsa veya {@code exp} yoksa {@code 0L} döner.
     *
     * @param token Geçerli JWT metni
     * @return Kalan geçerlilik süresi (milisaniye, minimum 0)
     */
    public long getRemainingExpirationMs(String token) {
        Date expiration = getClaimsFromToken(token).getExpiration();
        if (expiration == null) {
            return 0L;
        }
        return Math.max(0L, expiration.getTime() - System.currentTimeMillis());
    }

    /**
     * Refresh Token'ın kriptografik imzasını, geçerlilik süresini ve tipini (type = REFRESH) doğrular.
     * Bir Access Token gönderilirse veya süresi dolmuşsa istisna fırlatır.
     *
     * @param refreshToken İstemciden gelen refresh token metni
     * @throws BaseException Refresh token geçersiz, süresi dolmuş veya tipi yanlışsa
     */
    public void validateRefreshTokenOrThrow(String refreshToken) {
        validateTokenOrThrow(refreshToken);

        Claims claims = getClaimsFromToken(refreshToken);
        String tokenType = claims.get(CLAIM_TOKEN_TYPE, String.class);

        if (!TOKEN_TYPE_REFRESH.equals(tokenType)) {
            log.error("Token type mismatch: expected REFRESH but got [{}]", tokenType);
            throw new BaseException(MessageType.INVALID_REFRESH_TOKEN, "Provided token is not a valid refresh token");
        }
    }

    /**
     * Refresh Token geçerliliğini denetler ve içindeki e-posta adresini döner.
     *
     * @param refreshToken Doğrulanacak refresh token metni
     * @return Token'a ait kullanıcı e-posta adresi
     */
    public String getEmailFromRefreshToken(String refreshToken) {
        validateRefreshTokenOrThrow(refreshToken);
        return getEmailFromToken(refreshToken);
    }

    /**
     * Token geçerliliğini boolean olarak denetler.
     */
    public boolean validateToken(String token) {
        try {
            validateTokenOrThrow(token);
            return true;
        } catch (BaseException e) {
            return false;
        }
    }
}
