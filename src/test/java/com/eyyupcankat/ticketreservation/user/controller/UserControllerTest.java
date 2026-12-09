package com.eyyupcankat.ticketreservation.user.controller;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.eyyupcankat.ticketreservation.payment.service.SubMerchantService;
import com.eyyupcankat.ticketreservation.user.dto.UserCreateRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserResponseDto;
import com.eyyupcankat.ticketreservation.user.dto.UserRoleUpdateRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserUpdateRequestDto;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.service.UserService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * UserController MockMvc Slice Testleri.
 *
 * <p>Test stratejisi:
 * - standaloneSetup: Spring context başlatılmaz → Hızlı, izole testler.
 * - GlobalExceptionHandler + GlobalResponseHandler eklenir → Gerçek hata ve yanıt zarflama davranışı.
 * - PageableHandlerMethodArgumentResolver → Pageable parametrelerini çözümler.
 * - Service katmanı @Mock ile izole edilir → Yalnızca HTTP katmanı test edilir.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("UserController MockMvc Tests")
class UserControllerTest {

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    @Mock
    private UserService userService;

    @Mock
    private SubMerchantService subMerchantService;

    @InjectMocks
    private UserController userController;

    private UUID userId;
    private UserResponseDto userResponseDto;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();

        mockMvc = MockMvcBuilders.standaloneSetup(userController)
                .setControllerAdvice(
                        new GlobalExceptionHandler(),
                        new GlobalResponseHandler(objectMapper)
                )
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .build();

        userId = UUID.randomUUID();
        userResponseDto = UserResponseDto.builder()
                .id(userId)
                .email("test@example.com")
                .role(Role.USER)
                .isVerified(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
    }

    // ─── POST /api/v1/users ──────────────────────────────────────────────────────

    @Test
    @DisplayName("POST /users: Geçerli payload ile 201 CREATED ve ControllerResponse zarfı döner")
    void createUser_WithValidPayload_ShouldReturn201() throws Exception {
        UserCreateRequestDto request = UserCreateRequestDto.builder()
                .email("test@example.com")
                .password("pass123")
                .build();

        given(userService.createUser(any())).willReturn(userResponseDto);

        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is(201)))
                .andExpect(jsonPath("$.payload.email", is("test@example.com")))
                .andExpect(jsonPath("$.payload.role", is("USER")))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @DisplayName("POST /users: Blank email ile 400 ve alan bazlı validation hatası döner")
    void createUser_WithBlankEmail_ShouldReturn400() throws Exception {
        UserCreateRequestDto request = UserCreateRequestDto.builder()
                .email("")
                .password("pass123")
                .build();

        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.errorCode", is("BAD_REQUEST")))
                .andExpect(jsonPath("$.message.email").exists());
    }

    @Test
    @DisplayName("POST /users: Kısa password ile 400 ve Size validation hatası döner")
    void createUser_WithShortPassword_ShouldReturn400() throws Exception {
        UserCreateRequestDto request = UserCreateRequestDto.builder()
                .email("test@example.com")
                .password("12")
                .build();

        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message.password").exists());
    }

    @Test
    @DisplayName("POST /users: Mükerrer email ile 409 CONFLICT döner")
    void createUser_WithDuplicateEmail_ShouldReturn409() throws Exception {
        UserCreateRequestDto request = UserCreateRequestDto.builder()
                .email("existing@example.com")
                .password("pass123")
                .build();

        given(userService.createUser(any()))
                .willThrow(new BaseException(MessageType.USER_ALREADY_EXISTS, "email", "existing@example.com"));

        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode", is("2001")));
    }

    // ─── GET /api/v1/users/{id} ──────────────────────────────────────────────────

    @Test
    @DisplayName("GET /users/{id}: Mevcut kullanıcı 200 ile ControllerResponse zarfında döner")
    void getUserById_WhenExists_ShouldReturn200() throws Exception {
        given(userService.getUserById(userId)).willReturn(userResponseDto);

        mockMvc.perform(get("/api/v1/users/{id}", userId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.id", is(userId.toString())))
                .andExpect(jsonPath("$.payload.email", is("test@example.com")));
    }

    @Test
    @DisplayName("GET /users/{id}: Olmayan ID ile 404 NOT_FOUND döner")
    void getUserById_WhenNotFound_ShouldReturn404() throws Exception {
        given(userService.getUserById(userId))
                .willThrow(new BaseException(MessageType.USER_NOT_FOUND, "id", userId.toString()));

        mockMvc.perform(get("/api/v1/users/{id}", userId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("2000")));
    }

    // ─── GET /api/v1/users?email=... ─────────────────────────────────────────────

    @Test
    @DisplayName("GET /users?email=...: Mevcut email ile sayfalı listede 200 döner")
    void getUserByEmail_WhenExists_ShouldReturn200() throws Exception {
        given(userService.getUserByEmail("test@example.com")).willReturn(userResponseDto);

        mockMvc.perform(get("/api/v1/users").param("email", "test@example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.content", hasSize(1)))
                .andExpect(jsonPath("$.payload.content[0].email", is("test@example.com")));
    }

    // ─── GET /api/v1/users (paged) ───────────────────────────────────────────────

    @Test
    @DisplayName("GET /users: Sayfalı kullanıcı listesi ControllerResponse+PageResponse formatında döner")
    void getAllUsers_ShouldReturnPagedResponse() throws Exception {
        PageRequest pageable = PageRequest.of(0, 10);
        given(userService.getAllUsers(any()))
                .willReturn(new PageImpl<>(List.of(userResponseDto), pageable, 1));

        mockMvc.perform(get("/api/v1/users").param("page", "0").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.content", hasSize(1)))
                .andExpect(jsonPath("$.payload.totalElements", is(1)))
                .andExpect(jsonPath("$.payload.pageNumber", is(0)))
                .andExpect(jsonPath("$.payload.pageSize", is(10)));
    }

    // ─── DELETE /api/v1/users/{id} ───────────────────────────────────────────────

    @Test
    @DisplayName("DELETE /users/{id}: Başarılı silme 204 NO_CONTENT döner")
    void deleteUser_WhenExists_ShouldReturn204() throws Exception {
        doNothing().when(userService).deleteUser(userId);

        mockMvc.perform(delete("/api/v1/users/{id}", userId))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("DELETE /users/{id}: Olmayan ID ile 404 döner")
    void deleteUser_WhenNotFound_ShouldReturn404() throws Exception {
        doThrow(new BaseException(MessageType.USER_NOT_FOUND, "id", userId.toString()))
                .when(userService).deleteUser(userId);

        mockMvc.perform(delete("/api/v1/users/{id}", userId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("2000")));
    }

    // ─── PATCH /api/v1/users/{id}/verify ─────────────────────────────────────────

    @Test
    @DisplayName("PATCH /users/{id}/verify: Kullanıcı başarıyla onaylanır ve 200 döner")
    void verifyUser_WhenExists_ShouldReturn200() throws Exception {
        UserResponseDto verifiedDto = UserResponseDto.builder()
                .id(userId)
                .email("test@example.com")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .build();

        given(userService.verifyUser(userId)).willReturn(verifiedDto);

        mockMvc.perform(patch("/api/v1/users/{id}/verify", userId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.id", is(userId.toString())))
                .andExpect(jsonPath("$.payload.isVerified", is(true)));
    }

    @Test
    @DisplayName("PATCH /users/{id}/verify: Olmayan kullanıcı ile 404 döner")
    void verifyUser_WhenNotFound_ShouldReturn404() throws Exception {
        given(userService.verifyUser(userId))
                .willThrow(new BaseException(MessageType.USER_NOT_FOUND, "id", userId.toString()));

        mockMvc.perform(patch("/api/v1/users/{id}/verify", userId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("2000")));
    }

    // ─── PUT /api/v1/users/{id} ──────────────────────────────────────────────────

    @Test
    @DisplayName("PUT /users/{id}: Geçerli payload ile 200 döner")
    void updateUser_WithValidPayload_ShouldReturn200() throws Exception {
        UserUpdateRequestDto request = UserUpdateRequestDto.builder()
                .name("Updated Name")
                .phoneNumber("+905551234567")
                .build();

        UserResponseDto updatedDto = UserResponseDto.builder()
                .id(userId)
                .email("test@example.com")
                .name("Updated Name")
                .phoneNumber("+905551234567")
                .role(Role.USER)
                .build();

        given(userService.updateUser(eq(userId), any(UserUpdateRequestDto.class))).willReturn(updatedDto);

        mockMvc.perform(put("/api/v1/users/{id}", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.name", is("Updated Name")))
                .andExpect(jsonPath("$.payload.phoneNumber", is("+905551234567")));
    }

    @Test
    @DisplayName("PUT /users/{id}: Boş isim ile 400 Bad Request döner")
    void updateUser_WithBlankName_ShouldReturn400() throws Exception {
        UserUpdateRequestDto request = UserUpdateRequestDto.builder()
                .name("")
                .build();

        mockMvc.perform(put("/api/v1/users/{id}", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("PUT /users/{id}: Olmayan kullanıcı ile 404 döner")
    void updateUser_WhenNotFound_ShouldReturn404() throws Exception {
        UserUpdateRequestDto request = UserUpdateRequestDto.builder()
                .name("Updated Name")
                .build();

        given(userService.updateUser(eq(userId), any(UserUpdateRequestDto.class)))
                .willThrow(new BaseException(MessageType.USER_NOT_FOUND, "id", userId.toString()));

        mockMvc.perform(put("/api/v1/users/{id}", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("2000")));
    }

    // ─── PATCH /api/v1/users/{id}/role ──────────────────────────────────────────

    @Test
    @DisplayName("PATCH /users/{id}/role: Geçerli rol ile 200 döner")
    void updateUserRole_WithValidPayload_ShouldReturn200() throws Exception {
        UserRoleUpdateRequestDto request = UserRoleUpdateRequestDto.builder()
                .role(Role.ORGANIZER)
                .build();

        UserResponseDto updatedDto = UserResponseDto.builder()
                .id(userId)
                .email("test@example.com")
                .role(Role.ORGANIZER)
                .build();

        given(userService.updateUserRole(eq(userId), any(UserRoleUpdateRequestDto.class))).willReturn(updatedDto);

        mockMvc.perform(patch("/api/v1/users/{id}/role", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.role", is("ORGANIZER")));
    }

    @Test
    @DisplayName("PATCH /users/{id}/role: Null rol ile 400 Bad Request döner")
    void updateUserRole_WithNullRole_ShouldReturn400() throws Exception {
        UserRoleUpdateRequestDto request = UserRoleUpdateRequestDto.builder()
                .role(null)
                .build();

        mockMvc.perform(patch("/api/v1/users/{id}/role", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    // ─── PATCH /api/v1/users/{id}/suspend ───────────────────────────────────────

    @Test
    @DisplayName("PATCH /users/{id}/suspend: Kullanıcı askıya alınır ve 200 döner")
    void suspendUser_WhenExists_ShouldReturn200() throws Exception {
        UserResponseDto suspendedDto = UserResponseDto.builder()
                .id(userId)
                .email("test@example.com")
                .role(Role.USER)
                .isSuspended(true)
                .build();

        given(userService.suspendUser(userId, true)).willReturn(suspendedDto);

        mockMvc.perform(patch("/api/v1/users/{id}/suspend", userId)
                        .param("suspended", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.isSuspended", is(true)));
    }

    @Test
    @DisplayName("PATCH /users/{id}/suspend: Olmayan kullanıcı ile 404 döner")
    void suspendUser_WhenNotFound_ShouldReturn404() throws Exception {
        given(userService.suspendUser(userId, true))
                .willThrow(new BaseException(MessageType.USER_NOT_FOUND, "id", userId.toString()));

        mockMvc.perform(patch("/api/v1/users/{id}/suspend", userId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("2000")));
    }
}

