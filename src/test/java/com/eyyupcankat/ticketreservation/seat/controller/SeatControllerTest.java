package com.eyyupcankat.ticketreservation.seat.controller;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.eyyupcankat.ticketreservation.seat.dto.SeatBulkCreateRequestDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatBulkCreateResponseDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatRowSpecDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatSectionSpecDto;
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
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

    @Mock
    private SeatGenerationService seatGenerationService;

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

    // ─── POST /api/v1/seats/bulk ────────────────────────────────────────────────

    @Test
    @DisplayName("POST /seats/bulk: Geçerli parametrelerle 201 CREATED ve üretim özeti döner")
    void generateBulkSeats_WithValidPayload_ShouldReturn201() throws Exception {
        SeatBulkCreateRequestDto request = SeatBulkCreateRequestDto.builder()
                .eventId(eventId)
                .totalSeats(1000)
                .basePrice(BigDecimal.valueOf(150.00))
                .seatCodePrefix("A")
                .build();

        SeatBulkCreateResponseDto response = SeatBulkCreateResponseDto.builder()
                .eventId(eventId)
                .generatedCount(1000)
                .message("Successfully generated 1000 seats")
                .build();

        given(seatGenerationService.generateSeats(any(SeatBulkCreateRequestDto.class))).willReturn(response);

        mockMvc.perform(post("/api/v1/seats/bulk")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is(201)))
                .andExpect(jsonPath("$.payload.eventId", is(eventId.toString())))
                .andExpect(jsonPath("$.payload.generatedCount", is(1000)))
                .andExpect(jsonPath("$.payload.message").exists());
    }

    @Test
    @DisplayName("POST /seats/bulk: Bölüm/kategori bazlı geçerli payload ile 201 CREATED döner")
    void generateBulkSeats_WithSectionsPayload_ShouldReturn201() throws Exception {
        SeatBulkCreateRequestDto request = SeatBulkCreateRequestDto.builder()
                .eventId(eventId)
                .sections(List.of(
                        SeatSectionSpecDto.builder()
                                .sectionCode("VIP")
                                .rowCount(5)
                                .seatsPerRow(10)
                                .price(BigDecimal.valueOf(500.00))
                                .build()
                ))
                .build();

        SeatBulkCreateResponseDto response = SeatBulkCreateResponseDto.builder()
                .eventId(eventId)
                .generatedCount(50)
                .message("Successfully generated 50 seats")
                .build();

        given(seatGenerationService.generateSeats(any(SeatBulkCreateRequestDto.class))).willReturn(response);

        mockMvc.perform(post("/api/v1/seats/bulk")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is(201)))
                .andExpect(jsonPath("$.payload.eventId", is(eventId.toString())))
                .andExpect(jsonPath("$.payload.generatedCount", is(50)));
    }

    @Test
    @DisplayName("POST /seats/bulk: Null eventId ile 400 Bad Request döner")
    void generateBulkSeats_WithNullEventId_ShouldReturn400() throws Exception {
        SeatBulkCreateRequestDto request = SeatBulkCreateRequestDto.builder()
                .eventId(null)
                .totalSeats(10)
                .basePrice(BigDecimal.valueOf(100.00))
                .build();

        mockMvc.perform(post("/api/v1/seats/bulk")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.errorCode", is("BAD_REQUEST")))
                .andExpect(jsonPath("$.message.eventId").exists());
    }

    @Test
    @DisplayName("POST /seats/bulk: Servis SEATS_ALREADY_GENERATED fırlattığında 409 Conflict döner")
    void generateBulkSeats_WhenSeatsAlreadyGenerated_ShouldReturn409() throws Exception {
        SeatBulkCreateRequestDto request = SeatBulkCreateRequestDto.builder()
                .eventId(eventId)
                .totalSeats(10)
                .basePrice(BigDecimal.valueOf(100.00))
                .build();

        given(seatGenerationService.generateSeats(any(SeatBulkCreateRequestDto.class)))
                .willThrow(new BaseException(MessageType.SEATS_ALREADY_GENERATED, eventId.toString()));

        mockMvc.perform(post("/api/v1/seats/bulk")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status", is(409)))
                .andExpect(jsonPath("$.errorCode", is("4006")));
    }

    @Test
    @DisplayName("POST /seats/bulk: Mekan kapasitesi aşıldığında 400 Bad Request döner")
    void generateBulkSeats_WhenVenueCapacityExceeded_ShouldReturn400() throws Exception {
        SeatBulkCreateRequestDto request = SeatBulkCreateRequestDto.builder()
                .eventId(eventId)
                .totalSeats(5000)
                .basePrice(BigDecimal.valueOf(100.00))
                .build();

        given(seatGenerationService.generateSeats(any(SeatBulkCreateRequestDto.class)))
                .willThrow(new BaseException(MessageType.VENUE_CAPACITY_EXCEEDED, 5000, 1000, "Main Hall"));

        mockMvc.perform(post("/api/v1/seats/bulk")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.errorCode", is("4007")));
    }

    @Test
    @DisplayName("POST /seats/bulk: Sıfır koltuk adedi veya null eventId ile 400 Bad Request döner")
    void generateBulkSeats_WithInvalidPayload_ShouldReturn400() throws Exception {
        SeatBulkCreateRequestDto request = SeatBulkCreateRequestDto.builder()
                .eventId(null) // null eventId
                .totalSeats(0)  // min is 1
                .basePrice(BigDecimal.ZERO) // min is > 0
                .build();

        mockMvc.perform(post("/api/v1/seats/bulk")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.errorCode", is("BAD_REQUEST")))
                .andExpect(jsonPath("$.message.eventId").exists())
                .andExpect(jsonPath("$.message.totalSeats").exists())
                .andExpect(jsonPath("$.message.basePrice").exists());
    }

    @Test
    @DisplayName("POST /seats/bulk: Değişken koltuk sayılı satırlar (Amfitiyatro) ile 201 CREATED döner")
    void generateBulkSeats_WithVariableRowsAmphitheater_ShouldReturn201() throws Exception {
        SeatBulkCreateRequestDto request = SeatBulkCreateRequestDto.builder()
                .eventId(eventId)
                .sections(List.of(
                        SeatSectionSpecDto.builder()
                                .sectionCode("ORCHESTRA")
                                .price(BigDecimal.valueOf(300.00))
                                .rows(List.of(
                                        SeatRowSpecDto.builder().rowLabel("A").seatCount(10).build(),
                                        SeatRowSpecDto.builder().rowLabel("B").seatCount(12).build(),
                                        SeatRowSpecDto.builder().rowLabel("C").seatCount(14).price(BigDecimal.valueOf(350.00)).build()
                                ))
                                .build()
                ))
                .build();

        SeatBulkCreateResponseDto response = SeatBulkCreateResponseDto.builder()
                .eventId(eventId)
                .generatedCount(36)
                .message("Successfully generated 36 seats")
                .build();

        given(seatGenerationService.generateSeats(any(SeatBulkCreateRequestDto.class))).willReturn(response);

        mockMvc.perform(post("/api/v1/seats/bulk")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is(201)))
                .andExpect(jsonPath("$.payload.generatedCount", is(36)));
    }
}

