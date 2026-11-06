package com.eyyupcankat.ticketreservation.common.security.jwt;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import javax.crypto.SecretKey;
import java.util.Collections;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenProviderTest {

    private static final String TEST_SECRET_KEY = "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970";
    private static final long TEST_ACCESS_EXPIRATION_MS = 900000L; // 15 minutes
    private static final long TEST_REFRESH_EXPIRATION_MS = 86400000L; // 24 hours

    private JwtProperties jwtProperties;
    private JwtTokenProvider jwtTokenProvider;

    @BeforeEach
    void setUp() {
        jwtProperties = new JwtProperties();
        jwtProperties.setSecretKey(TEST_SECRET_KEY);
        jwtProperties.setExpirationMs(TEST_ACCESS_EXPIRATION_MS);
        jwtProperties.setRefreshExpirationMs(TEST_REFRESH_EXPIRATION_MS);

        jwtTokenProvider = new JwtTokenProvider(jwtProperties);
    }

    @Test
    @DisplayName("Should generate valid Access Token with email and role")
    void shouldGenerateValidAccessTokenWithEmailAndRole() {
        String email = "organizer@example.com";
        Role role = Role.ORGANIZER;

        String token = jwtTokenProvider.generateAccessToken(email, role);

        assertThat(token).isNotBlank();
        assertThat(jwtTokenProvider.validateToken(token)).isTrue();
        assertThat(jwtTokenProvider.getEmailFromToken(token)).isEqualTo(email);
        assertThat(jwtTokenProvider.getRoleFromToken(token)).isEqualTo(role);
    }

    @Test
    @DisplayName("Should throw BaseException when generating token with null role (Fail-Secure)")
    void shouldThrowExceptionWhenRoleIsNull() {
        assertThatThrownBy(() -> jwtTokenProvider.generateAccessToken("test@example.com", null))
                .isInstanceOf(BaseException.class)
                .hasFieldOrPropertyWithValue("messageType", MessageType.AUTHENTICATION_ROLE_NOT_FOUND);
    }

    @Test
    @DisplayName("Should throw BaseException when generating token with blank email")
    void shouldThrowExceptionWhenEmailIsBlank() {
        assertThatThrownBy(() -> jwtTokenProvider.generateAccessToken("  ", Role.USER))
                .isInstanceOf(BaseException.class)
                .hasFieldOrPropertyWithValue("messageType", MessageType.AUTHENTICATION_ROLE_NOT_FOUND);
    }

    @Test
    @DisplayName("Should generate token from Authentication principal and authority")
    void shouldGenerateTokenFromAuthentication() {
        String email = "admin@ticket.com";
        Authentication authentication = new UsernamePasswordAuthenticationToken(
                email,
                null,
                Collections.singletonList(new SimpleGrantedAuthority("ROLE_ADMIN")));

        String token = jwtTokenProvider.generateAccessToken(authentication);

        assertThat(token).isNotBlank();
        assertThat(jwtTokenProvider.validateToken(token)).isTrue();
        assertThat(jwtTokenProvider.getEmailFromToken(token)).isEqualTo(email);
        assertThat(jwtTokenProvider.getRoleFromToken(token)).isEqualTo(Role.ADMIN);
    }

    @Test
    @DisplayName("Should throw BaseException when Authentication has no authorities (Fail-Secure)")
    void shouldThrowExceptionWhenAuthenticationHasNoRoles() {
        Authentication authentication = new UsernamePasswordAuthenticationToken(
                "no-role@ticket.com",
                null,
                Collections.emptyList());

        assertThatThrownBy(() -> jwtTokenProvider.generateAccessToken(authentication))
                .isInstanceOf(BaseException.class)
                .hasFieldOrPropertyWithValue("messageType", MessageType.AUTHENTICATION_ROLE_NOT_FOUND);
    }

    @Test
    @DisplayName("Should generate and validate long-lived Refresh Token")
    void shouldGenerateAndValidateRefreshToken() {
        String email = "customer@ticket.com";

        String refreshToken = jwtTokenProvider.generateRefreshToken(email);

        assertThat(refreshToken).isNotBlank();
        assertThat(jwtTokenProvider.validateToken(refreshToken)).isTrue();
        assertThat(jwtTokenProvider.getEmailFromRefreshToken(refreshToken)).isEqualTo(email);
    }

    @Test
    @DisplayName("Should throw INVALID_REFRESH_TOKEN when Access Token is passed as Refresh Token")
    void shouldThrowExceptionWhenAccessTokenPassedToRefreshTokenValidation() {
        String accessToken = jwtTokenProvider.generateAccessToken("user@ticket.com", Role.USER);

        assertThatThrownBy(() -> jwtTokenProvider.validateRefreshTokenOrThrow(accessToken))
                .isInstanceOf(BaseException.class)
                .hasFieldOrPropertyWithValue("messageType", MessageType.INVALID_REFRESH_TOKEN);
    }

    @Test
    @DisplayName("Should throw BaseException with TOKEN_EXPIRED when token is expired")
    void shouldThrowExceptionWhenTokenIsExpired() {
        SecretKey key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(TEST_SECRET_KEY));
        Date past = new Date(System.currentTimeMillis() - 10000); // 10 seconds ago

        String expiredToken = Jwts.builder()
                .subject("expired@example.com")
                .claim("role", Role.USER.name())
                .issuedAt(new Date(past.getTime() - 10000))
                .expiration(past)
                .signWith(key)
                .compact();

        assertThatThrownBy(() -> jwtTokenProvider.validateTokenOrThrow(expiredToken))
                .isInstanceOf(BaseException.class)
                .hasFieldOrPropertyWithValue("messageType", MessageType.TOKEN_EXPIRED);

        assertThat(jwtTokenProvider.validateToken(expiredToken)).isFalse();
    }

    @Test
    @DisplayName("Should throw BaseException with INVALID_TOKEN when token is malformed")
    void shouldThrowExceptionWhenTokenIsMalformed() {
        String malformedToken = "not.a.valid.jwt.token.string";

        assertThatThrownBy(() -> jwtTokenProvider.validateTokenOrThrow(malformedToken))
                .isInstanceOf(BaseException.class)
                .hasFieldOrPropertyWithValue("messageType", MessageType.INVALID_TOKEN);

        assertThat(jwtTokenProvider.validateToken(malformedToken)).isFalse();
    }

    @Test
    @DisplayName("Should throw BaseException with INVALID_TOKEN when token signature is invalid")
    void shouldThrowExceptionWhenTokenSignatureIsInvalid() {
        String differentSecret = "5367566B59703373367639792F423F4528482B4D6251655468576D5A71347437";
        SecretKey differentKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(differentSecret));

        String tamperedToken = Jwts.builder()
                .subject("tampered@example.com")
                .claim("role", Role.USER.name())
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60000))
                .signWith(differentKey)
                .compact();

        assertThatThrownBy(() -> jwtTokenProvider.validateTokenOrThrow(tamperedToken))
                .isInstanceOf(BaseException.class)
                .hasFieldOrPropertyWithValue("messageType", MessageType.INVALID_TOKEN);

        assertThat(jwtTokenProvider.validateToken(tamperedToken)).isFalse();
    }

    @Test
    @DisplayName("Should throw BaseException with INVALID_TOKEN when token is null or blank")
    void shouldThrowExceptionWhenTokenIsNullOrBlank() {
        assertThatThrownBy(() -> jwtTokenProvider.validateTokenOrThrow(null))
                .isInstanceOf(BaseException.class)
                .hasFieldOrPropertyWithValue("messageType", MessageType.INVALID_TOKEN);

        assertThatThrownBy(() -> jwtTokenProvider.validateTokenOrThrow("   "))
                .isInstanceOf(BaseException.class)
                .hasFieldOrPropertyWithValue("messageType", MessageType.INVALID_TOKEN);
    }
}
