package com.eyyupcankat.ticketreservation.venue.controller;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.eyyupcankat.ticketreservation.venue.dto.VenueCreateRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueResponseDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueUpdateRequestDto;
import com.eyyupcankat.ticketreservation.venue.service.VenueService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * VenueController MockMvc Slice Testleri.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("VenueController MockMvc Tests")
class VenueControllerTest {

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    @Mock
    private VenueService venueService;

    @InjectMocks
    private VenueController venueController;

    private UUID venueId;
    private VenueResponseDto venueResponseDto;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();

        mockMvc = MockMvcBuilders.standaloneSetup(venueController)
                .setControllerAdvice(
                        new GlobalExceptionHandler(),
                        new GlobalResponseHandler(objectMapper)
                )
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .build();

        venueId = UUID.randomUUID();
        venueResponseDto = VenueResponseDto.builder()
                .id(venueId)
                .name("Zorlu PSM")
                .city("Istanbul")
                .address("Zorlu Center, Besiktas")
                .build();
    }

    // ─── POST /api/v1/venues ─────────────────────────────────────────────────────

    @Test
    @DisplayName("POST /venues: Geçerli payload ile 201 ve mekan bilgisi döner")
    void createVenue_WithValidPayload_ShouldReturn201() throws Exception {
        VenueCreateRequestDto request = VenueCreateRequestDto.builder()
                .name("Zorlu PSM")
                .city("Istanbul")
                .address("Zorlu Center, Besiktas")
                .build();

        given(venueService.createVenue(any())).willReturn(venueResponseDto);

        mockMvc.perform(post("/api/v1/venues")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is(201)))
                .andExpect(jsonPath("$.payload.name", is("Zorlu PSM")))
                .andExpect(jsonPath("$.payload.city", is("Istanbul")));
    }

    @Test
    @DisplayName("POST /venues: Blank name ile 400 ve validation hatası döner")
    void createVenue_WithBlankName_ShouldReturn400() throws Exception {
        VenueCreateRequestDto request = VenueCreateRequestDto.builder()
                .name("")
                .city("Istanbul")
                .address("Some address")
                .build();

        mockMvc.perform(post("/api/v1/venues")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message.name").exists());
    }

    @Test
    @DisplayName("POST /venues: Tüm alanlar boş ise çoklu validation hataları döner")
    void createVenue_WithAllFieldsBlank_ShouldReturn400WithMultipleErrors() throws Exception {
        VenueCreateRequestDto request = VenueCreateRequestDto.builder()
                .name("")
                .city("")
                .address("")
                .build();

        mockMvc.perform(post("/api/v1/venues")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message.name").exists())
                .andExpect(jsonPath("$.message.city").exists())
                .andExpect(jsonPath("$.message.address").exists());
    }

    @Test
    @DisplayName("POST /venues: Mükerrer isimle 409 CONFLICT döner")
    void createVenue_WithDuplicateName_ShouldReturn409() throws Exception {
        VenueCreateRequestDto request = VenueCreateRequestDto.builder()
                .name("Zorlu PSM")
                .city("Istanbul")
                .address("Address")
                .build();

        given(venueService.createVenue(any()))
                .willThrow(new BaseException(MessageType.DATA_INTEGRITY_VIOLATION,
                        "Venue with name 'Zorlu PSM' already exists."));

        mockMvc.perform(post("/api/v1/venues")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode", is("1002")));
    }

    // ─── GET /api/v1/venues/{id} ─────────────────────────────────────────────────

    @Test
    @DisplayName("GET /venues/{id}: Mevcut mekan 200 döner")
    void getVenueById_WhenExists_ShouldReturn200() throws Exception {
        given(venueService.getVenueById(venueId)).willReturn(venueResponseDto);

        mockMvc.perform(get("/api/v1/venues/{id}", venueId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.name", is("Zorlu PSM")));
    }

    @Test
    @DisplayName("GET /venues/{id}: Olmayan mekan 500 (GENERAL_EXCEPTION) döner")
    void getVenueById_WhenNotFound_ShouldReturn500() throws Exception {
        given(venueService.getVenueById(venueId))
                .willThrow(new BaseException(MessageType.GENERAL_EXCEPTION));

        mockMvc.perform(get("/api/v1/venues/{id}", venueId))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.errorCode", is("1000")));
    }

    // ─── GET /api/v1/venues ──────────────────────────────────────────────────────

    @Test
    @DisplayName("GET /venues: Sayfalı mekan listesi döner")
    void getAllVenues_ShouldReturnPagedResponse() throws Exception {
        given(venueService.getVenues(any(), any(), any()))
                .willReturn(new PageImpl<>(List.of(venueResponseDto), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/api/v1/venues").param("page", "0").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.content", hasSize(1)))
                .andExpect(jsonPath("$.payload.totalElements", is(1)));
    }

    // ─── GET /api/v1/venues?city=... ─────────────────────────────────────────────

    @Test
    @DisplayName("GET /venues?city=...: Şehre göre filtrelenmiş mekan listesi döner")
    void getVenuesByCity_ShouldReturnFilteredPage() throws Exception {
        given(venueService.getVenues(any(), any(), any()))
                .willReturn(new PageImpl<>(List.of(venueResponseDto), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/api/v1/venues")
                        .param("city", "Istanbul")
                        .param("page", "0").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.content[0].city", is("Istanbul")));
    }

    // ─── DELETE /api/v1/venues/{id} ──────────────────────────────────────────────

    @Test
    @DisplayName("DELETE /venues/{id}: Başarılı silme 204 döner")
    void deleteVenue_WhenExists_ShouldReturn204() throws Exception {
        doNothing().when(venueService).deleteVenue(venueId);

        mockMvc.perform(delete("/api/v1/venues/{id}", venueId))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("DELETE /venues/{id}: Olmayan mekan 500 döner")
    void deleteVenue_WhenNotFound_ShouldReturn500() throws Exception {
        doThrow(new BaseException(MessageType.GENERAL_EXCEPTION))
                .when(venueService).deleteVenue(venueId);

        mockMvc.perform(delete("/api/v1/venues/{id}", venueId))
                .andExpect(status().isInternalServerError());
    }

    // ─── PUT /api/v1/venues/{id} ─────────────────────────────────────────────────

    @Test
    @DisplayName("PUT /venues/{id}: Geçerli payload ile 200 döner")
    void updateVenue_WithValidPayload_ShouldReturn200() throws Exception {
        VenueUpdateRequestDto request = VenueUpdateRequestDto.builder()
                .name("Zorlu PSM Ana Tiyatro")
                .city("Istanbul")
                .address("Zorlu Center Kat 1")
                .capacity(2500)
                .build();

        VenueResponseDto updatedDto = VenueResponseDto.builder()
                .id(venueId)
                .name("Zorlu PSM Ana Tiyatro")
                .city("Istanbul")
                .address("Zorlu Center Kat 1")
                .capacity(2500)
                .build();

        given(venueService.updateVenue(eq(venueId), any(VenueUpdateRequestDto.class))).willReturn(updatedDto);

        mockMvc.perform(put("/api/v1/venues/{id}", venueId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.name", is("Zorlu PSM Ana Tiyatro")))
                .andExpect(jsonPath("$.payload.capacity", is(2500)));
    }

    @Test
    @DisplayName("PUT /venues/{id}: Boş isim ile 400 Bad Request döner")
    void updateVenue_WithBlankName_ShouldReturn400() throws Exception {
        VenueUpdateRequestDto request = VenueUpdateRequestDto.builder()
                .name("")
                .city("Istanbul")
                .address("Zorlu Center Kat 1")
                .build();

        mockMvc.perform(put("/api/v1/venues/{id}", venueId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("PUT /venues/{id}: Olmayan mekan ile 404 döner")
    void updateVenue_WhenNotFound_ShouldReturn404() throws Exception {
        VenueUpdateRequestDto request = VenueUpdateRequestDto.builder()
                .name("Updated Venue")
                .city("Istanbul")
                .address("Address")
                .build();

        given(venueService.updateVenue(eq(venueId), any(VenueUpdateRequestDto.class)))
                .willThrow(new BaseException(MessageType.VENUE_NOT_FOUND, "id", venueId.toString()));

        mockMvc.perform(put("/api/v1/venues/{id}", venueId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("6000")));
    }
}

