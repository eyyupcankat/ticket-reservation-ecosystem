package com.eyyupcankat.ticketreservation.seat.controller;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.service.SeatLockService;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
@DisplayName("SeatLockController MockMvc Slice Tests")
class SeatLockControllerTest {

        private MockMvc mockMvc;

        @Mock
        private SeatLockService seatLockService;

        @Mock
        private SecurityService securityService;

        @InjectMocks
        private SeatLockController seatLockController;

        private UUID seatId;
        private UUID userId;
        private User testUser;
        private SeatResponseDto lockedSeatResponseDto;
        private SeatResponseDto availableSeatResponseDto;

        @BeforeEach
        void setUp() {
                ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
                mockMvc = MockMvcBuilders.standaloneSetup(seatLockController)
                                .setControllerAdvice(new GlobalExceptionHandler(),
                                                new GlobalResponseHandler(objectMapper))
                                .build();

                seatId = UUID.randomUUID();
                userId = UUID.randomUUID();

                testUser = User.builder()
                                .email("user@example.com")
                                .role(Role.USER)
                                .build();
                testUser.setId(userId);

                lockedSeatResponseDto = SeatResponseDto.builder()
                                .id(seatId)
                                .seatCode("A-1")
                                .price(BigDecimal.valueOf(150))
                                .status(SeatStatus.LOCKED)
                                .lockedBy(userId)
                                .lockExpiresAt(Instant.now().plusSeconds(600))
                                .version(1L)
                                .build();

                availableSeatResponseDto = SeatResponseDto.builder()
                                .id(seatId)
                                .seatCode("A-1")
                                .price(BigDecimal.valueOf(150))
                                .status(SeatStatus.AVAILABLE)
                                .version(2L)
                                .build();
        }

        @Nested
        @DisplayName("POST /api/v1/seats/{id}/lock Tests")
        class LockSeatEndpointTests {

                @Test
                @DisplayName("GIVEN Available seat WHEN lock called THEN returns 200 OK and locked seat response")
                void lockSeat_WhenSuccessful_ShouldReturn200() throws Exception {
                        given(securityService.getAuthenticatedUser()).willReturn(testUser);
                        given(seatLockService.lockSeat(eq(seatId), eq(userId))).willReturn(lockedSeatResponseDto);

                        mockMvc.perform(post("/api/v1/seats/{id}/lock", seatId)
                                        .contentType(MediaType.APPLICATION_JSON))
                                        .andExpect(status().isOk())
                                        .andExpect(jsonPath("$.status", is(200)))
                                        .andExpect(jsonPath("$.payload.id", is(seatId.toString())))
                                        .andExpect(jsonPath("$.payload.status", is("LOCKED")))
                                        .andExpect(jsonPath("$.payload.lockedBy", is(userId.toString())));
                }

                @Test
                @DisplayName("GIVEN Seat locked by another WHEN lock called THEN returns 409 Conflict")
                void lockSeat_WhenAlreadyLockedByOther_ShouldReturn409() throws Exception {
                        given(securityService.getAuthenticatedUser()).willReturn(testUser);
                        given(seatLockService.lockSeat(eq(seatId), eq(userId)))
                                        .willThrow(new BaseException(MessageType.SEAT_ALREADY_LOCKED_BY_OTHER, "A-1"));

                        mockMvc.perform(post("/api/v1/seats/{id}/lock", seatId)
                                        .contentType(MediaType.APPLICATION_JSON))
                                        .andExpect(status().isConflict())
                                        .andExpect(jsonPath("$.status", is(409)))
                                        .andExpect(jsonPath("$.errorCode", is("4009")));
                }

                @Test
                @DisplayName("GIVEN Blocked/Ineligible seat WHEN lock called THEN returns 400 Bad Request")
                void lockSeat_WhenNotEligible_ShouldReturn400() throws Exception {
                        given(securityService.getAuthenticatedUser()).willReturn(testUser);
                        given(seatLockService.lockSeat(eq(seatId), eq(userId)))
                                        .willThrow(new BaseException(MessageType.SEAT_NOT_ELIGIBLE_FOR_LOCK, "A-1",
                                                        "BLOCKED"));

                        mockMvc.perform(post("/api/v1/seats/{id}/lock", seatId)
                                        .contentType(MediaType.APPLICATION_JSON))
                                        .andExpect(status().isBadRequest())
                                        .andExpect(jsonPath("$.status", is(400)))
                                        .andExpect(jsonPath("$.errorCode", is("4002")));
                }

                @Test
                @DisplayName("GIVEN Non-existent seat WHEN lock called THEN returns 404 Not Found")
                void lockSeat_WhenSeatNotFound_ShouldReturn404() throws Exception {
                        given(securityService.getAuthenticatedUser()).willReturn(testUser);
                        given(seatLockService.lockSeat(eq(seatId), eq(userId)))
                                        .willThrow(new BaseException(MessageType.SEAT_NOT_FOUND, "id",
                                                        seatId.toString()));

                        mockMvc.perform(post("/api/v1/seats/{id}/lock", seatId)
                                        .contentType(MediaType.APPLICATION_JSON))
                                        .andExpect(status().isNotFound())
                                        .andExpect(jsonPath("$.status", is(404)))
                                        .andExpect(jsonPath("$.errorCode", is("4000")));
                }

                @Nested
                @DisplayName("POST /api/v1/seats/{id}/unlock Tests")
                class UnlockSeatEndpointTests {

                        @Test
                        @DisplayName("GIVEN Locked seat WHEN unlocked by owner THEN returns 200 OK and available seat response")
                        void unlockSeat_WhenSuccessful_ShouldReturn200() throws Exception {
                                given(securityService.getAuthenticatedUser()).willReturn(testUser);
                                given(seatLockService.unlockSeat(eq(seatId), eq(userId), eq(false)))
                                                .willReturn(availableSeatResponseDto);

                                mockMvc.perform(post("/api/v1/seats/{id}/unlock", seatId)
                                                .contentType(MediaType.APPLICATION_JSON))
                                                .andExpect(status().isOk())
                                                .andExpect(jsonPath("$.status", is(200)))
                                                .andExpect(jsonPath("$.payload.id", is(seatId.toString())))
                                                .andExpect(jsonPath("$.payload.status", is("AVAILABLE")));
                        }

                        @Test
                        @DisplayName("GIVEN Locked seat WHEN unauthorized user calls unlock THEN returns 403 Forbidden")
                        void unlockSeat_WhenUnauthorized_ShouldReturn403() throws Exception {
                                given(securityService.getAuthenticatedUser()).willReturn(testUser);
                                given(seatLockService.unlockSeat(eq(seatId), eq(userId), eq(false)))
                                                .willThrow(new BaseException(MessageType.SEAT_UNLOCK_FORBIDDEN, "A-1"));

                                mockMvc.perform(post("/api/v1/seats/{id}/unlock", seatId)
                                                .contentType(MediaType.APPLICATION_JSON))
                                                .andExpect(status().isForbidden())
                                                .andExpect(jsonPath("$.status", is(403)))
                                                .andExpect(jsonPath("$.errorCode", is("4010")));
                        }

                        @Test
                        @DisplayName("GIVEN Non-locked seat WHEN unlock called THEN returns 400 Bad Request")
                        void unlockSeat_WhenSeatNotLocked_ShouldReturn400() throws Exception {
                                given(securityService.getAuthenticatedUser()).willReturn(testUser);
                                given(seatLockService.unlockSeat(eq(seatId), eq(userId), eq(false)))
                                                .willThrow(new BaseException(MessageType.SEAT_NOT_ELIGIBLE_FOR_LOCK,
                                                                "A-1",
                                                                "AVAILABLE"));

                                mockMvc.perform(post("/api/v1/seats/{id}/unlock", seatId)
                                                .contentType(MediaType.APPLICATION_JSON))
                                                .andExpect(status().isBadRequest())
                                                .andExpect(jsonPath("$.status", is(400)))
                                                .andExpect(jsonPath("$.errorCode", is("4002")));
                        }
                }
        }
}
