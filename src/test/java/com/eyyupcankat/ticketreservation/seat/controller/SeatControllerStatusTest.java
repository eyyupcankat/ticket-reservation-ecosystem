package com.eyyupcankat.ticketreservation.seat.controller;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatStatusChangeRequestDto;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.service.SeatGenerationService;
import com.eyyupcankat.ticketreservation.seat.service.SeatService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.UUID;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
@DisplayName("SeatController Status Transition Web Slice Tests")
class SeatControllerStatusTest {

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    @Mock
    private SeatService seatService;

    @Mock
    private SeatGenerationService seatGenerationService;

    @InjectMocks
    private SeatController seatController;

    private UUID seatId;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        mockMvc = MockMvcBuilders.standaloneSetup(seatController)
                .setControllerAdvice(
                        new GlobalExceptionHandler(),
                        new GlobalResponseHandler(objectMapper)
                )
                .build();

        seatId = UUID.randomUUID();
    }

    @Test
    @DisplayName("PATCH /seats/{id}/status: Block seat returns 200 OK")
    void shouldReturn200WhenSeatIsBlocked() throws Exception {
        SeatStatusChangeRequestDto request = SeatStatusChangeRequestDto.builder()
                .targetStatus(SeatStatus.BLOCKED)
                .build();

        SeatResponseDto response = SeatResponseDto.builder()
                .id(seatId)
                .seatCode("A-101")
                .price(BigDecimal.valueOf(100))
                .status(SeatStatus.BLOCKED)
                .build();

        given(seatService.updateSeatStatus(eq(seatId), any(SeatStatusChangeRequestDto.class)))
                .willReturn(response);

        mockMvc.perform(patch("/api/v1/seats/{id}/status", seatId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.status", is("BLOCKED")));
    }

    @Test
    @DisplayName("PATCH /seats/{id}/status: Unblock seat returns 200 OK")
    void shouldReturn200WhenSeatIsUnblocked() throws Exception {
        SeatStatusChangeRequestDto request = SeatStatusChangeRequestDto.builder()
                .targetStatus(SeatStatus.AVAILABLE)
                .build();

        SeatResponseDto response = SeatResponseDto.builder()
                .id(seatId)
                .seatCode("A-101")
                .price(BigDecimal.valueOf(100))
                .status(SeatStatus.AVAILABLE)
                .build();

        given(seatService.updateSeatStatus(eq(seatId), any(SeatStatusChangeRequestDto.class)))
                .willReturn(response);

        mockMvc.perform(patch("/api/v1/seats/{id}/status", seatId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.status", is("AVAILABLE")));
    }

    @Test
    @DisplayName("PATCH /seats/{id}/status: Invalid transition to SOLD via admin endpoint returns 400 Bad Request")
    void shouldReturn400WhenDirectSoldTransitionAttempted() throws Exception {
        SeatStatusChangeRequestDto request = SeatStatusChangeRequestDto.builder()
                .targetStatus(SeatStatus.SOLD)
                .build();

        given(seatService.updateSeatStatus(eq(seatId), any(SeatStatusChangeRequestDto.class)))
                .willThrow(new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, SeatStatus.AVAILABLE, SeatStatus.SOLD));

        mockMvc.perform(patch("/api/v1/seats/{id}/status", seatId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("4008")));
    }

    @Test
    @DisplayName("PATCH /seats/{id}/status: Missing targetStatus returns 400 Validation Error")
    void shouldReturn400WhenTargetStatusIsNull() throws Exception {
        mockMvc.perform(patch("/api/v1/seats/{id}/status", seatId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("PATCH /seats/{id}/status: Non-existent seat returns 404 Not Found")
    void shouldReturn404WhenSeatNotFound() throws Exception {
        SeatStatusChangeRequestDto request = SeatStatusChangeRequestDto.builder()
                .targetStatus(SeatStatus.BLOCKED)
                .build();

        given(seatService.updateSeatStatus(eq(seatId), any(SeatStatusChangeRequestDto.class)))
                .willThrow(new BaseException(MessageType.SEAT_NOT_FOUND, "id", seatId.toString()));

        mockMvc.perform(patch("/api/v1/seats/{id}/status", seatId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("4000")));
    }
}

