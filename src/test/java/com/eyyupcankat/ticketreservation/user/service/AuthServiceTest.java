package com.eyyupcankat.ticketreservation.user.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.blacklist.TokenBlacklistService;
import com.eyyupcankat.ticketreservation.common.security.jwt.JwtProperties;
import com.eyyupcankat.ticketreservation.common.security.jwt.JwtTokenProvider;
import com.eyyupcankat.ticketreservation.user.dto.AuthLoginRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.AuthRegisterRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.AuthResponseDto;
import com.eyyupcankat.ticketreservation.user.dto.RefreshTokenRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserResponseDto;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.mapper.UserMapper;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * AuthService iş mantığı ve kurallarını doğrulayan izole Mockito Birim Testleri.
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private JwtTokenProvider jwtTokenProvider;

    @Mock
    private JwtProperties jwtProperties;

    @Mock
    private UserMapper userMapper;

    @Mock
    private TokenBlacklistService tokenBlacklistService;

    @InjectMocks
    private AuthServiceImpl authService;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Standart USER başarıyla kaydedilmeli; parola hashlenmeli, isVerified=true olmalı ve token dönmeli")
    void shouldRegisterUserSuccessfully() {
        AuthRegisterRequestDto request = AuthRegisterRequestDto.builder()
                .email("test.user@example.com")
                .password("StrongPass123!")
                .role(Role.USER)
                .build();

        given(userRepository.existsByEmailIgnoreCase("test.user@example.com")).willReturn(false);
        given(passwordEncoder.encode("StrongPass123!")).willReturn("$2a$12$hashedPassword");

        User savedUser = User.builder()
                .email("test.user@example.com")
                .password("$2a$12$hashedPassword")
                .role(Role.USER)
                .isVerified(true)
                .build();
        savedUser.setId(UUID.randomUUID());

        given(userRepository.save(any(User.class))).willReturn(savedUser);
        given(jwtTokenProvider.generateAccessToken("test.user@example.com", Role.USER)).willReturn("mockAccessToken");
        given(jwtTokenProvider.generateRefreshToken("test.user@example.com")).willReturn("mockRefreshToken");
        given(jwtProperties.getExpirationMs()).willReturn(900_000L);

        UserResponseDto userResponseDto = UserResponseDto.builder()
                .id(savedUser.getId())
                .email("test.user@example.com")
                .role(Role.USER)
                .isVerified(true)
                .createdAt(LocalDateTime.now())
                .build();
        given(userMapper.toResponseDto(savedUser)).willReturn(userResponseDto);

        AuthResponseDto response = authService.register(request);

        assertThat(response).isNotNull();
        assertThat(response.getAccessToken()).isEqualTo("mockAccessToken");
        assertThat(response.getRefreshToken()).isEqualTo("mockRefreshToken");
        assertThat(response.getTokenType()).isEqualTo("Bearer");
        assertThat(response.getExpiresIn()).isEqualTo(900_000L);
        assertThat(response.getUser()).isNotNull();
        assertThat(response.getUser().getEmail()).isEqualTo("test.user@example.com");
        assertThat(response.getUser().isVerified()).isTrue();

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        assertThat(userCaptor.getValue().isVerified()).isTrue();
    }

    @Test
    @DisplayName("Organizatör kaydolurken isVerified alanı false olarak ayarlanmalı (Admin onayı gerekliliği)")
    void shouldRegisterOrganizerWithUnverifiedStatus() {
        AuthRegisterRequestDto request = AuthRegisterRequestDto.builder()
                .email("organizer@example.com")
                .password("StrongPass123!")
                .role(Role.ORGANIZER)
                .build();

        given(userRepository.existsByEmailIgnoreCase("organizer@example.com")).willReturn(false);
        given(passwordEncoder.encode("StrongPass123!")).willReturn("$2a$12$hashedPassword");

        User savedUser = User.builder()
                .email("organizer@example.com")
                .password("$2a$12$hashedPassword")
                .role(Role.ORGANIZER)
                .isVerified(false)
                .build();
        savedUser.setId(UUID.randomUUID());

        given(userRepository.save(any(User.class))).willReturn(savedUser);
        given(jwtTokenProvider.generateAccessToken("organizer@example.com", Role.ORGANIZER)).willReturn("mockAccessToken");
        given(jwtTokenProvider.generateRefreshToken("organizer@example.com")).willReturn("mockRefreshToken");
        given(jwtProperties.getExpirationMs()).willReturn(900_000L);

        UserResponseDto userResponseDto = UserResponseDto.builder()
                .id(savedUser.getId())
                .email("organizer@example.com")
                .role(Role.ORGANIZER)
                .isVerified(false)
                .build();
        given(userMapper.toResponseDto(savedUser)).willReturn(userResponseDto);

        AuthResponseDto response = authService.register(request);

        assertThat(response).isNotNull();
        assertThat(response.getUser().isVerified()).isFalse();

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        assertThat(userCaptor.getValue().isVerified()).isFalse();
    }

    @Test
    @DisplayName("Mükerrer e-posta ile kayıt denendiğinde USER_ALREADY_EXISTS hatası fırlatılmalı")
    void shouldThrowExceptionWhenRegisteringWithExistingEmail() {
        AuthRegisterRequestDto request = AuthRegisterRequestDto.builder()
                .email("existing@example.com")
                .password("Password123!")
                .build();

        given(userRepository.existsByEmailIgnoreCase("existing@example.com")).willReturn(true);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.USER_ALREADY_EXISTS);
    }

    @Test
    @DisplayName("Geçerli kimlik bilgileriyle giriş başarılı olmalı ve token paketi dönmeli")
    void shouldLoginSuccessfullyWithValidCredentials() {
        AuthLoginRequestDto request = AuthLoginRequestDto.builder()
                .email("user@example.com")
                .password("Password123!")
                .build();

        Authentication mockAuth = mock(Authentication.class);
        given(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class))).willReturn(mockAuth);

        User user = User.builder()
                .email("user@example.com")
                .password("$2a$12$hashed")
                .role(Role.USER)
                .isVerified(true)
                .build();
        user.setId(UUID.randomUUID());

        given(userRepository.findByEmailIgnoreCase("user@example.com")).willReturn(Optional.of(user));
        given(jwtTokenProvider.generateAccessToken("user@example.com", Role.USER)).willReturn("mockAccessToken");
        given(jwtTokenProvider.generateRefreshToken("user@example.com")).willReturn("mockRefreshToken");
        given(jwtProperties.getExpirationMs()).willReturn(900_000L);

        UserResponseDto userResponseDto = UserResponseDto.builder()
                .id(user.getId())
                .email("user@example.com")
                .role(Role.USER)
                .build();
        given(userMapper.toResponseDto(user)).willReturn(userResponseDto);

        AuthResponseDto response = authService.login(request);

        assertThat(response).isNotNull();
        assertThat(response.getAccessToken()).isEqualTo("mockAccessToken");
        assertThat(response.getRefreshToken()).isEqualTo("mockRefreshToken");
        assertThat(response.getUser().getEmail()).isEqualTo("user@example.com");
    }

    @Test
    @DisplayName("Hatalı parola durumunda INVALID_CREDENTIALS fırlatılmalı (Fail-Secure)")
    void shouldThrowInvalidCredentialsWhenAuthenticationFails() {
        AuthLoginRequestDto request = AuthLoginRequestDto.builder()
                .email("user@example.com")
                .password("WrongPassword")
                .build();

        given(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .willThrow(new BadCredentialsException("Bad credentials"));

        assertThatThrownBy(() -> authService.login(request))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.INVALID_CREDENTIALS);
    }

    @Test
    @DisplayName("Geçerli Refresh Token ile yeni Access Token başarıyla üretilmeli")
    void shouldRefreshTokenSuccessfullyWithValidRefreshToken() {
        String refreshToken = "valid.mock.refresh.token";
        RefreshTokenRequestDto request = new RefreshTokenRequestDto(refreshToken);

        doNothing().when(jwtTokenProvider).validateRefreshTokenOrThrow(refreshToken);
        given(jwtTokenProvider.getEmailFromToken(refreshToken)).willReturn("user@example.com");
        given(jwtTokenProvider.getJtiFromToken(refreshToken)).willReturn("refresh-jti-1");
        given(jwtTokenProvider.getIssuedAtEpochSecondFromToken(refreshToken)).willReturn(1_700_000_000L);
        given(tokenBlacklistService.isTokenRevoked("refresh-jti-1", "user@example.com", 1_700_000_000L))
                .willReturn(false);

        User user = User.builder()
                .email("user@example.com")
                .role(Role.USER)
                .build();
        user.setId(UUID.randomUUID());

        given(userRepository.findByEmailIgnoreCase("user@example.com")).willReturn(Optional.of(user));
        given(jwtTokenProvider.generateAccessToken("user@example.com", Role.USER)).willReturn("brandNewAccessToken");
        given(jwtProperties.getExpirationMs()).willReturn(900_000L);

        UserResponseDto userResponseDto = UserResponseDto.builder()
                .id(user.getId())
                .email("user@example.com")
                .role(Role.USER)
                .build();
        given(userMapper.toResponseDto(user)).willReturn(userResponseDto);

        AuthResponseDto response = authService.refreshToken(request);

        assertThat(response).isNotNull();
        assertThat(response.getAccessToken()).isEqualTo("brandNewAccessToken");
        assertThat(response.getRefreshToken()).isEqualTo(refreshToken);
        assertThat(response.getUser().getEmail()).isEqualTo("user@example.com");
    }

    @Test
    @DisplayName("Geçersiz veya süresi dolmuş Refresh Token durumunda fırlatılan hata dışarı iletilmeli")
    void shouldThrowExceptionWhenRefreshTokenIsInvalid() {
        String invalidToken = "invalid.token";
        RefreshTokenRequestDto request = new RefreshTokenRequestDto(invalidToken);

        doThrow(new BaseException(MessageType.INVALID_REFRESH_TOKEN, "Token is expired"))
                .when(jwtTokenProvider).validateRefreshTokenOrThrow(invalidToken);

        assertThatThrownBy(() -> authService.refreshToken(request))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.INVALID_REFRESH_TOKEN);
    }

    @Test
    @DisplayName("Aktif oturumu olan kullanıcı GET /me çağrısında profilini başarıyla alabilmeli")
    void shouldGetCurrentUserSuccessfullyWhenAuthenticated() {
        String email = "current.user@example.com";
        Authentication authentication = mock(Authentication.class);
        given(authentication.isAuthenticated()).willReturn(true);
        given(authentication.getName()).willReturn(email);

        SecurityContext securityContext = mock(SecurityContext.class);
        given(securityContext.getAuthentication()).willReturn(authentication);
        SecurityContextHolder.setContext(securityContext);

        User user = User.builder()
                .email(email)
                .role(Role.USER)
                .build();
        user.setId(UUID.randomUUID());

        given(userRepository.findByEmailIgnoreCase(email)).willReturn(Optional.of(user));

        UserResponseDto userResponseDto = UserResponseDto.builder()
                .id(user.getId())
                .email(email)
                .role(Role.USER)
                .build();
        given(userMapper.toResponseDto(user)).willReturn(userResponseDto);

        UserResponseDto result = authService.getCurrentUser();

        assertThat(result).isNotNull();
        assertThat(result.getEmail()).isEqualTo(email);
    }

    @Test
    @DisplayName("Oturum açılmamışsa veya anonim kullanıcı ise GET /me UNAUTHORIZED fırlatmalı")
    void shouldThrowUnauthorizedWhenNoAuthenticationInSecurityContext() {
        SecurityContextHolder.clearContext();

        assertThatThrownBy(() -> authService.getCurrentUser())
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.UNAUTHORIZED);
    }

    @Test
    @DisplayName("Askıya alınmış kullanıcı giriş yapmaya çalıştığında ACCOUNT_SUSPENDED fırlatılmalı")
    void shouldThrowAccountSuspendedWhenUserIsSuspendedOnLogin() {
        String email = "suspended@example.com";
        AuthLoginRequestDto request = AuthLoginRequestDto.builder()
                .email(email)
                .password("Password123!")
                .build();

        given(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .willThrow(new LockedException("User account is locked"));

        assertThatThrownBy(() -> authService.login(request))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.ACCOUNT_SUSPENDED);
    }

    @Test
    @DisplayName("Askıya alınmış kullanıcı veritabanında isSuspended=true ise login ACCOUNT_SUSPENDED fırlatmalı")
    void shouldThrowAccountSuspendedWhenDbUserIsSuspended() {
        String email = "suspended@example.com";
        AuthLoginRequestDto request = AuthLoginRequestDto.builder()
                .email(email)
                .password("Password123!")
                .build();

        Authentication auth = mock(Authentication.class);
        given(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class))).willReturn(auth);

        User user = User.builder()
                .email(email)
                .role(Role.USER)
                .isSuspended(true)
                .build();
        user.setId(UUID.randomUUID());

        given(userRepository.findByEmailIgnoreCase(email)).willReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.login(request))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.ACCOUNT_SUSPENDED);
    }

    @Test
    @DisplayName("Askıya alınmış kullanıcı refresh token ile yeni token almaya çalışırsa ACCOUNT_SUSPENDED fırlatılmalı")
    void shouldThrowAccountSuspendedWhenUserIsSuspendedOnRefreshToken() {
        String email = "suspended@example.com";
        String token = "validRefreshToken";
        RefreshTokenRequestDto request = RefreshTokenRequestDto.builder()
                .refreshToken(token)
                .build();

        doNothing().when(jwtTokenProvider).validateRefreshTokenOrThrow(token);
        given(jwtTokenProvider.getEmailFromToken(token)).willReturn(email);
        given(jwtTokenProvider.getJtiFromToken(token)).willReturn("refresh-jti-2");
        given(jwtTokenProvider.getIssuedAtEpochSecondFromToken(token)).willReturn(1_700_000_000L);
        given(tokenBlacklistService.isTokenRevoked("refresh-jti-2", email, 1_700_000_000L))
                .willReturn(false);

        User user = User.builder()
                .email(email)
                .role(Role.USER)
                .isSuspended(true)
                .build();
        user.setId(UUID.randomUUID());

        given(userRepository.findByEmailIgnoreCase(email)).willReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.refreshToken(request))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.ACCOUNT_SUSPENDED);
    }
}

