package com.eyyupcankat.ticketreservation.seat.controller;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.service.SeatService;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SeatController MockMvc Slice Testleri.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("SeatController MockMvc Tests")
class SeatControllerTest {

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    @Mock
    private SeatService seatService;

    @InjectMocks
    private SeatController seatController;

    private UUID seatId;
    private UUID eventId;
    private SeatResponseDto seatResponseDto;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();

        mockMvc = MockMvcBuilders.standaloneSetup(seatController)
                .setControllerAdvice(
                        new GlobalExceptionHandler(),
                        new GlobalResponseHandler(objectMapper)
                )
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .build();

        seatId = UUID.randomUUID();
        eventId = UUID.randomUUID();

        seatResponseDto = SeatResponseDto.builder()
                .id(seatId)
                .eventId(eventId)
                .seatCode("A-01")
                .price(BigDecimal.valueOf(250.00))
                .status(SeatStatus.AVAILABLE)
                .version(0L)
                .build();
    }

    // ─── GET /api/v1/seats/{id} ──────────────────────────────────────────────────

    @Test
    @DisplayName("GET /seats/{id}: Mevcut koltuk 200 döner")
    void getSeatById_WhenExists_ShouldReturn200() throws Exception {
        given(seatService.getSeatById(seatId)).willReturn(seatResponseDto);

        mockMvc.perform(get("/api/v1/seats/{id}", seatId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.seatCode", is("A-01")))
                .andExpect(jsonPath("$.payload.status", is("AVAILABLE")))
                .andExpect(jsonPath("$.payload.price", is(250.00)));
    }

    @Test
    @DisplayName("GET /seats/{id}: Olmayan koltuk 404 döner")
    void getSeatById_WhenNotFound_ShouldReturn404() throws Exception {
        given(seatService.getSeatById(seatId))
                .willThrow(new BaseException(MessageType.SEAT_NOT_FOUND, "id", seatId.toString()));

        mockMvc.perform(get("/api/v1/seats/{id}", seatId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("4000")));
    }

    // ─── GET /api/v1/seats/by-event/{eventId} ────────────────────────────────────

    @Test
    @DisplayName("GET /seats/by-event/{eventId}: Etkinliğe ait koltuk listesi döner")
    void getSeatsByEventId_ShouldReturnList() throws Exception {
        given(seatService.getSeatsByEventId(eventId)).willReturn(List.of(seatResponseDto));

        mockMvc.perform(get("/api/v1/seats/by-event/{eventId}", eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload", hasSize(1)))
                .andExpect(jsonPath("$.payload[0].seatCode", is("A-01")));
    }

    @Test
    @DisplayName("GET /seats/by-event/{eventId}: Boş etkinlik için boş liste döner")
    void getSeatsByEventId_WhenNoSeats_ShouldReturnEmptyList() throws Exception {
        given(seatService.getSeatsByEventId(eventId)).willReturn(List.of());

        mockMvc.perform(get("/api/v1/seats/by-event/{eventId}", eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload", hasSize(0)));
    }

    // ─── GET /api/v1/seats/by-event/{eventId}/filter ─────────────────────────────

    @Test
    @DisplayName("GET /seats/by-event/{eventId}/filter: Statüye göre sayfalı koltuk listesi döner")
    void getSeatsByEventIdAndStatus_ShouldReturnPagedResponse() throws Exception {
        given(seatService.getSeatsByEventIdAndStatus(eq(eventId), eq(SeatStatus.AVAILABLE), any()))
                .willReturn(new PageImpl<>(List.of(seatResponseDto), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/seats/by-event/{eventId}/filter", eventId)
                        .param("status", "AVAILABLE")
                        .param("page", "0").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.content", hasSize(1)))
                .andExpect(jsonPath("$.payload.totalElements", is(1)));
    }

    // ─── GET /api/v1/seats/by-event/{eventId}/available-count ────────────────────

    @Test
    @DisplayName("GET /seats/by-event/{eventId}/available-count: Müsait koltuk sayısı döner")
    void countAvailableSeats_ShouldReturnCount() throws Exception {
        given(seatService.countAvailableSeats(eventId)).willReturn(120L);

        mockMvc.perform(get("/api/v1/seats/by-event/{eventId}/available-count", eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload", is(120)));
    }

    @Test
    @DisplayName("GET /seats/by-event/{eventId}/available-count: Sıfır koltuk kaldığında 0 döner")
    void countAvailableSeats_WhenNoneAvailable_ShouldReturnZero() throws Exception {
        given(seatService.countAvailableSeats(eventId)).willReturn(0L);

        mockMvc.perform(get("/api/v1/seats/by-event/{eventId}/available-count", eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload", is(0)));
    }
}

