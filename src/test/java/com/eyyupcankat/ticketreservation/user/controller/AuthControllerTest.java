package com.eyyupcankat.ticketreservation.user.controller;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.eyyupcankat.ticketreservation.user.dto.AuthLoginRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.AuthRegisterRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.AuthResponseDto;
import com.eyyupcankat.ticketreservation.user.dto.LogoutRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.RefreshTokenRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserResponseDto;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.service.AuthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * AuthController MockMvc REST Uç Noktası Slice Testleri.
 */
@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Mock
    private AuthService authService;

    @InjectMocks
    private AuthController authController;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(authController)
                .setControllerAdvice(
                        new GlobalExceptionHandler(),
                        new GlobalResponseHandler(objectMapper)
                )
                .build();
    }

    @Test
    @DisplayName("POST /api/v1/auth/register → Geçerli istekte 201 Created ve zarflanmış AuthResponseDto dönmeli")
    void shouldRegisterUserAndReturn201WithWrappedResponse() throws Exception {
        AuthRegisterRequestDto request = AuthRegisterRequestDto.builder()
                .email("newuser@example.com")
                .password("StrongPassword123")
                .role(Role.USER)
                .build();

        UserResponseDto userDto = UserResponseDto.builder()
                .id(UUID.randomUUID())
                .email("newuser@example.com")
                .role(Role.USER)
                .isVerified(true)
                .createdAt(LocalDateTime.now())
                .build();

        AuthResponseDto authResponse = AuthResponseDto.builder()
                .accessToken("mock.jwt.access.token")
                .refreshToken("mock.jwt.refresh.token")
                .tokenType("Bearer")
                .expiresIn(900_000L)
                .user(userDto)
                .build();

        given(authService.register(any(AuthRegisterRequestDto.class))).willReturn(authResponse);

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is(201)))
                .andExpect(jsonPath("$.payload.accessToken", is("mock.jwt.access.token")))
                .andExpect(jsonPath("$.payload.refreshToken", is("mock.jwt.refresh.token")))
                .andExpect(jsonPath("$.payload.tokenType", is("Bearer")))
                .andExpect(jsonPath("$.payload.user.email", is("newuser@example.com")));
    }

    @Test
    @DisplayName("POST /api/v1/auth/register → Geçersiz e-posta veya kısa parola ile 400 Bad Request dönmeli")
    void shouldFailRegistrationWhenValidationFails() throws Exception {
        AuthRegisterRequestDto invalidRequest = AuthRegisterRequestDto.builder()
                .email("invalid-email-format")
                .password("123") // min 6 kuralını ihlal eder
                .build();

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.message.email").exists())
                .andExpect(jsonPath("$.message.password").exists());
    }

    @Test
    @DisplayName("POST /api/v1/auth/login → Geçerli kimlik bilgilerinde 200 OK ve token paketi dönmeli")
    void shouldLoginSuccessfullyAndReturn200WithWrappedResponse() throws Exception {
        AuthLoginRequestDto request = AuthLoginRequestDto.builder()
                .email("user@example.com")
                .password("Secret123!")
                .build();

        AuthResponseDto authResponse = AuthResponseDto.builder()
                .accessToken("mock.login.access.token")
                .refreshToken("mock.login.refresh.token")
                .tokenType("Bearer")
                .expiresIn(900_000L)
                .build();

        given(authService.login(any(AuthLoginRequestDto.class))).willReturn(authResponse);

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.accessToken", is("mock.login.access.token")))
                .andExpect(jsonPath("$.payload.refreshToken", is("mock.login.refresh.token")));
    }

    @Test
    @DisplayName("POST /api/v1/auth/login → Hatalı kimlik bilgilerinde 401 Unauthorized ve INVALID_CREDENTIALS dönmeli")
    void shouldFailLoginWhenCredentialsAreInvalid() throws Exception {
        AuthLoginRequestDto request = AuthLoginRequestDto.builder()
                .email("user@example.com")
                .password("WrongPassword")
                .build();

        given(authService.login(any(AuthLoginRequestDto.class)))
                .willThrow(new BaseException(MessageType.INVALID_CREDENTIALS));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status", is(401)))
                .andExpect(jsonPath("$.errorCode", is("2005")))
                .andExpect(jsonPath("$.message", is("Invalid email or password.")));
    }

    @Test
    @DisplayName("POST /api/v1/auth/refresh → Geçerli Refresh Token ile 200 OK ve yenilenmiş Access Token dönmeli")
    void shouldRefreshTokenSuccessfullyAndReturn200() throws Exception {
        RefreshTokenRequestDto request = new RefreshTokenRequestDto("valid.refresh.token");

        AuthResponseDto authResponse = AuthResponseDto.builder()
                .accessToken("brand.new.access.token")
                .refreshToken("valid.refresh.token")
                .tokenType("Bearer")
                .expiresIn(900_000L)
                .build();

        given(authService.refreshToken(any(RefreshTokenRequestDto.class))).willReturn(authResponse);

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.accessToken", is("brand.new.access.token")));
    }

    @Test
    @DisplayName("POST /api/v1/auth/refresh → Boş token gönderildiğinde 400 Bad Request dönmeli")
    void shouldFailRefreshWhenTokenIsMissing() throws Exception {
        RefreshTokenRequestDto invalidRequest = new RefreshTokenRequestDto("");

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.message.refreshToken").exists());
    }

    @Test
    @DisplayName("GET /api/v1/auth/me → Aktif oturumda 200 OK ve kullanıcı profili dönmeli")
    void shouldGetCurrentUserSuccessfullyAndReturn200() throws Exception {
        UserResponseDto userDto = UserResponseDto.builder()
                .id(UUID.randomUUID())
                .email("active.user@example.com")
                .role(Role.USER)
                .isVerified(true)
                .build();

        given(authService.getCurrentUser()).willReturn(userDto);

        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.email", is("active.user@example.com")));
    }

    @Test
    @DisplayName("GET /api/v1/auth/me → Oturum açılmamışsa 401 Unauthorized dönmeli")
    void shouldReturn401WhenCurrentUserIsNotAuthenticated() throws Exception {
        given(authService.getCurrentUser()).willThrow(new BaseException(MessageType.UNAUTHORIZED));

        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status", is(401)))
                .andExpect(jsonPath("$.errorCode", is("1006")));
    }

    @Test
    @DisplayName("POST /api/v1/auth/logout → Geçerli Authorization başlığı ve refreshToken ile 200 OK dönmeli")
    void shouldLogoutSingleDeviceSuccessfullyAndReturn200() throws Exception {
        LogoutRequestDto request = LogoutRequestDto.builder()
                .refreshToken("valid.refresh.token")
                .build();

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid.access.token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.message", is("Logged out successfully from current device.")));

        verify(authService).logout(eq("Bearer valid.access.token"), any(LogoutRequestDto.class));
    }

    @Test
    @DisplayName("POST /api/v1/auth/logout → Boş refreshToken gönderildiğinde 400 Bad Request dönmeli")
    void shouldFailLogoutWhenRefreshTokenIsBlank() throws Exception {
        LogoutRequestDto invalidRequest = LogoutRequestDto.builder()
                .refreshToken("")
                .build();

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid.access.token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.message.refreshToken").exists());
    }

    @Test
    @DisplayName("POST /api/v1/auth/logout-all → Geçerli Authorization başlığı ile 200 OK dönmeli")
    void shouldLogoutAllDevicesSuccessfullyAndReturn200() throws Exception {
        mockMvc.perform(post("/api/v1/auth/logout-all")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid.access.token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.message", is("Logged out successfully from all devices.")));

        verify(authService).logoutAll("Bearer valid.access.token");
    }
}

