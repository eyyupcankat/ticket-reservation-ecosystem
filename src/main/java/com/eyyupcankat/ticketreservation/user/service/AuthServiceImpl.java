package com.eyyupcankat.ticketreservation.user.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.blacklist.TokenBlacklistService;
import com.eyyupcankat.ticketreservation.common.security.jwt.JwtProperties;
import com.eyyupcankat.ticketreservation.common.security.jwt.JwtTokenProvider;
import com.eyyupcankat.ticketreservation.user.dto.AuthLoginRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.AuthRegisterRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.AuthResponseDto;
import com.eyyupcankat.ticketreservation.user.dto.LogoutRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.RefreshTokenRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserResponseDto;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.mapper.UserMapper;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;

/**
 * Kimlik doğrulama, kullanıcı kayıt ve token yaşam döngüsü iş kurallarını yürüten servis implementasyonu.
 *
 * <p><b>Mimari Prensipler ve Tasarım Kararları:</b>
 * <ul>
 *   <li><b>Fail-Secure İlkesi:</b> Geçersiz parola veya e-posta durumunda hata bastırılmaz;
 *       açıkça {@link MessageType#INVALID_CREDENTIALS} ile {@link BaseException} fırlatılır.</li>
 *   <li><b>Tek Yönlü Parola Hashleme (BCrypt):</b> Açık metin parola veritabanına asla yazılmaz;
 *       {@link PasswordEncoder#encode(CharSequence)} ile kriptografik olarak tuzlanıp (salted) hash'lenir.</li>
 *   <li><b>Organizatör Doğrulama Kuralı:</b> Kayıt olan kullanıcı {@link Role#ORGANIZER} ise
 *       hesabı varsayılan olarak onaysız ({@code isVerified = false}) başlar.
 *       Standart son kullanıcılar ({@link Role#USER}) ise doğrudan aktif ({@code isVerified = true}) edilir.</li>
 *   <li><b>Token Güvenliği:</b> Refresh Token ile yeni bir Access Token üretilirken token'ın tipi
 *       (type = REFRESH), imzası ve geçerlilik süresi {@link JwtTokenProvider#validateRefreshTokenOrThrow(String)}
 *       tarafından denetlenir.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private static final String BEARER_PREFIX = "Bearer ";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider jwtTokenProvider;
    private final JwtProperties jwtProperties;
    private final UserMapper userMapper;
    private final TokenBlacklistService tokenBlacklistService;

    /**
     * Yeni bir kullanıcı kaydeder.
     *
     * @param request Kayıt bilgileri (e-posta, parola, talep edilen rol)
     * @return Üretilen Access & Refresh token ve kullanıcı profili
     * @throws BaseException E-posta zaten kayıtlıysa (USER_ALREADY_EXISTS)
     */
    @Override
    @Transactional
    public AuthResponseDto register(AuthRegisterRequestDto request) {
        String normalizedEmail = request.getEmail().trim().toLowerCase();
        log.debug("Processing registration request for email: [{}]", normalizedEmail);

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            log.warn("Registration rejected: User with email [{}] already exists", normalizedEmail);
            throw new BaseException(MessageType.USER_ALREADY_EXISTS, "email", normalizedEmail);
        }

        Role role = request.getRole() != null ? request.getRole() : Role.USER;
        boolean isVerified = role != Role.ORGANIZER;

        User user = User.builder()
                .email(normalizedEmail)
                .password(passwordEncoder.encode(request.getPassword()))
                .role(role)
                .isVerified(isVerified)
                .build();

        User savedUser = userRepository.save(user);
        log.info("New user registered successfully: id [{}], email [{}], role [{}], isVerified [{}]",
                savedUser.getId(), savedUser.getEmail(), savedUser.getRole(), savedUser.isVerified());

        String accessToken = jwtTokenProvider.generateAccessToken(savedUser.getEmail(), savedUser.getRole());
        String refreshToken = jwtTokenProvider.generateRefreshToken(savedUser.getEmail());

        return AuthResponseDto.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .tokenType("Bearer")
                .expiresIn(jwtProperties.getExpirationMs())
                .user(userMapper.toResponseDto(savedUser))
                .build();
    }

    /**
     * Kullanıcı kimliğini doğrular ve sisteme giriş yaptırır.
     *
     * @param request Giriş bilgileri (e-posta, parola)
     * @return Yeni üretilen Access & Refresh token ve kullanıcı profili
     * @throws BaseException Hatalı kimlik bilgisi (INVALID_CREDENTIALS) veya kullanıcı bulunamazsa (USER_NOT_FOUND)
     */
    @Override
    @Transactional(readOnly = true)
    public AuthResponseDto login(AuthLoginRequestDto request) {
        String normalizedEmail = request.getEmail().trim().toLowerCase();
        log.debug("Processing login authentication for email: [{}]", normalizedEmail);

        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(normalizedEmail, request.getPassword())
            );
        } catch (LockedException | DisabledException e) {
            log.warn("Login rejected: Account is suspended for email [{}]", normalizedEmail);
            throw new BaseException(MessageType.ACCOUNT_SUSPENDED);
        } catch (AuthenticationException e) {
            log.warn("Login authentication failed for email [{}]: {}", normalizedEmail, e.getMessage());
            throw new BaseException(MessageType.INVALID_CREDENTIALS);
        }

        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> {
                    log.error("User authenticated successfully but not found in repository: [{}]", normalizedEmail);
                    return new BaseException(MessageType.USER_NOT_FOUND, "email", normalizedEmail);
                });

        if (user.isSuspended()) {
            log.warn("Login blocked: Account is suspended for email [{}]", normalizedEmail);
            throw new BaseException(MessageType.ACCOUNT_SUSPENDED);
        }

        String accessToken = jwtTokenProvider.generateAccessToken(user.getEmail(), user.getRole());
        String refreshToken = jwtTokenProvider.generateRefreshToken(user.getEmail());

        log.info("User logged in successfully: email [{}], role [{}]", user.getEmail(), user.getRole());

        return AuthResponseDto.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .tokenType("Bearer")
                .expiresIn(jwtProperties.getExpirationMs())
                .user(userMapper.toResponseDto(user))
                .build();
    }

    /**
     * Geçerli bir Refresh Token ile yeni bir Access Token üretir.
     *
     * @param request Refresh Token içeren istek
     * @return Yeni Access Token içeren güncellenmiş token paketi
     * @throws BaseException Refresh token geçersizse veya kullanıcı bulunamazsa
     */
    @Override
    @Transactional(readOnly = true)
    public AuthResponseDto refreshToken(RefreshTokenRequestDto request) {
        log.debug("Processing access token refresh request");

        jwtTokenProvider.validateRefreshTokenOrThrow(request.getRefreshToken());
        String email = jwtTokenProvider.getEmailFromToken(request.getRefreshToken());
        String jti = jwtTokenProvider.getJtiFromToken(request.getRefreshToken());
        long issuedAtEpochSecond = jwtTokenProvider.getIssuedAtEpochSecondFromToken(request.getRefreshToken());

        if (tokenBlacklistService.isTokenRevoked(jti, email, issuedAtEpochSecond)) {
            log.warn("Refresh token rejected: Token [jti={}] for user [{}] has been revoked", jti, email);
            throw new BaseException(MessageType.TOKEN_REVOKED);
        }

        User user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> {
                    log.error("User not found for valid refresh token subject: [{}]", email);
                    return new BaseException(MessageType.USER_NOT_FOUND, "email", email);
                });

        if (user.isSuspended()) {
            log.warn("Refresh token rejected: Account is suspended for user [{}]", email);
            throw new BaseException(MessageType.ACCOUNT_SUSPENDED);
        }

        String newAccessToken = jwtTokenProvider.generateAccessToken(user.getEmail(), user.getRole());
        log.info("Access token successfully refreshed for user: [{}]", user.getEmail());

        return AuthResponseDto.builder()
                .accessToken(newAccessToken)
                .refreshToken(request.getRefreshToken())
                .tokenType("Bearer")
                .expiresIn(jwtProperties.getExpirationMs())
                .user(userMapper.toResponseDto(user))
                .build();
    }

    /**
     * Güvenlik bağlamındaki (SecurityContext) aktif kullanıcının profil bilgilerini döner.
     *
     * @return Oturum açan kullanıcının DTO profili
     * @throws BaseException Oturum açılmamışsa (UNAUTHORIZED) veya kullanıcı DB'de yoksa (USER_NOT_FOUND)
     */
    @Override
    @Transactional(readOnly = true)
    public UserResponseDto getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || "anonymousUser".equalsIgnoreCase(authentication.getName())) {
            log.warn("Access to /me rejected: No active authentication in SecurityContext");
            throw new BaseException(MessageType.UNAUTHORIZED);
        }

        String email = authentication.getName();
        log.debug("Fetching profile for currently authenticated user: [{}]", email);

        User user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> {
                    log.error("Authenticated user [{}] not found in database", email);
                    return new BaseException(MessageType.USER_NOT_FOUND, "email", email);
                });

        return userMapper.toResponseDto(user);
    }

    /**
     * {@inheritDoc}
     *
     * <p><b>Akış ve Güvenlik Kontrolleri:</b>
     * <ol>
     *   <li>{@code Authorization} başlığındaki Bearer Access Token ayrıştırılır ve doğrulanır.</li>
     *   <li>{@link SecurityContextHolder} içinde aktif bir oturum varsa Access Token sahibiyle eşleştiği teyit edilir.</li>
     *   <li>İstek gövdesindeki Refresh Token doğrulanır ve sahibinin Access Token sahibiyle aynı olduğu
     *       (IDOR koruması) kontrol edilir.</li>
     *   <li>Her iki token'ın {@code jti} kimliği kendi kalan TTL süreleriyle Redis kara listesine alınır.</li>
     * </ol>
     */
    @Override
    public void logout(String authorizationHeader, LogoutRequestDto request) {
        String accessToken = extractBearerTokenOrThrow(authorizationHeader);
        jwtTokenProvider.validateAccessTokenOrThrow(accessToken);

        String accessEmail = jwtTokenProvider.getEmailFromToken(accessToken);
        verifySecurityContextConsistency(accessEmail);

        String refreshToken = request.getRefreshToken();
        jwtTokenProvider.validateRefreshTokenOrThrow(refreshToken);

        String refreshEmail = jwtTokenProvider.getEmailFromToken(refreshToken);
        if (!accessEmail.equalsIgnoreCase(refreshEmail)) {
            log.warn("IDOR attempt on logout: access token owner [{}] != refresh token owner [{}]",
                    accessEmail, refreshEmail);
            throw new BaseException(MessageType.ACCESS_DENIED);
        }

        String accessJti = jwtTokenProvider.getJtiFromToken(accessToken);
        long accessRemainingTtlMs = jwtTokenProvider.getRemainingExpirationMs(accessToken);

        String refreshJti = jwtTokenProvider.getJtiFromToken(refreshToken);
        long refreshRemainingTtlMs = jwtTokenProvider.getRemainingExpirationMs(refreshToken);

        tokenBlacklistService.blacklistToken(accessJti, accessRemainingTtlMs);
        tokenBlacklistService.blacklistToken(refreshJti, refreshRemainingTtlMs);
        log.info("Single-device logout completed for user [{}]", accessEmail);
    }

    /**
     * {@inheritDoc}
     *
     * <p><b>Akış:</b> Mevcut Access Token kara listeye alınır ve kullanıcı bazlı
     * {@code blacklist:user:{email}:revoked_before} zaman damgası epoch saniye olarak Refresh Token
     * ömrü kadar Redis'e yazılır.
     */
    @Override
    public void logoutAll(String authorizationHeader) {
        String accessToken = extractBearerTokenOrThrow(authorizationHeader);
        jwtTokenProvider.validateAccessTokenOrThrow(accessToken);

        String accessEmail = jwtTokenProvider.getEmailFromToken(accessToken);
        verifySecurityContextConsistency(accessEmail);

        String accessJti = jwtTokenProvider.getJtiFromToken(accessToken);
        long accessRemainingTtlMs = jwtTokenProvider.getRemainingExpirationMs(accessToken);
        long revokedBeforeEpochSecond = Instant.now().getEpochSecond();

        tokenBlacklistService.blacklistToken(accessJti, accessRemainingTtlMs);
        tokenBlacklistService.revokeAllUserTokensBefore(
                accessEmail,
                revokedBeforeEpochSecond,
                jwtProperties.getRefreshExpirationMs()
        );
        log.info("Global logout (all devices) completed for user [{}]", accessEmail);
    }

    private String extractBearerTokenOrThrow(String authorizationHeader) {
        if (!StringUtils.hasText(authorizationHeader) || !authorizationHeader.startsWith(BEARER_PREFIX)) {
            throw new BaseException(MessageType.UNAUTHORIZED);
        }
        String token = authorizationHeader.substring(BEARER_PREFIX.length()).trim();
        if (!StringUtils.hasText(token)) {
            throw new BaseException(MessageType.UNAUTHORIZED);
        }
        return token;
    }

    private void verifySecurityContextConsistency(String tokenEmail) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.isAuthenticated()
                && !"anonymousUser".equalsIgnoreCase(authentication.getName())
                && !tokenEmail.equalsIgnoreCase(authentication.getName())) {
            log.warn("SecurityContext mismatch on logout: authenticated [{}] != token owner [{}]",
                    authentication.getName(), tokenEmail);
            throw new BaseException(MessageType.ACCESS_DENIED);
        }
    }
}

