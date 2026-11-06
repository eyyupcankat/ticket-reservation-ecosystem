package com.eyyupcankat.ticketreservation.venue.controller;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueSeatMapResponseDto;
import com.eyyupcankat.ticketreservation.venue.service.VenueSeatMapService;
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

import java.util.UUID;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * VenueSeatMapController MockMvc Slice Testleri.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("VenueSeatMapController MockMvc Tests")
class VenueSeatMapControllerTest {

        private MockMvc mockMvc;
        private ObjectMapper objectMapper;

        @Mock
        private VenueSeatMapService venueSeatMapService;

        @InjectMocks
        private VenueSeatMapController venueSeatMapController;

        private UUID venueId;
        private VenueSeatMapResponseDto responseDto;

        @BeforeEach
        void setUp() {
                objectMapper = new ObjectMapper().findAndRegisterModules();

                mockMvc = MockMvcBuilders.standaloneSetup(venueSeatMapController)
                                .setControllerAdvice(
                                                new GlobalExceptionHandler(),
                                                new GlobalResponseHandler(objectMapper))
                                .build();

                venueId = UUID.randomUUID();
                responseDto = VenueSeatMapResponseDto.builder()
                                .venueId(venueId)
                                .layoutJson("{\"blocks\":[{\"id\":\"VIP\",\"seats\":50}]}")
                                .build();
        }

        // ─── PUT /api/v1/venues/{id}/seat-map ───────────────────────────────────────

        @Test
        @DisplayName("PUT /seat-map: Geçerli kroki JSON ile 200 OK döner")
        void saveOrUpdateSeatMap_WithValidPayload_ShouldReturn200() throws Exception {
                VenueSeatMapRequestDto request = VenueSeatMapRequestDto.builder()
                                .layoutJson("{\"blocks\":[{\"id\":\"VIP\",\"seats\":50}]}")
                                .build();

                given(venueSeatMapService.saveOrUpdateSeatMap(eq(venueId), any(VenueSeatMapRequestDto.class)))
                                .willReturn(responseDto);

                mockMvc.perform(put("/api/v1/venues/{id}/seat-map", venueId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status", is(200)))
                                .andExpect(jsonPath("$.payload.venueId", is(venueId.toString())))
                                .andExpect(jsonPath("$.payload.layoutJson").exists());
        }

        @Test
        @DisplayName("PUT /seat-map: Blank layoutJson ile 400 Bad Request döner")
        void saveOrUpdateSeatMap_WithBlankLayout_ShouldReturn400() throws Exception {
                VenueSeatMapRequestDto request = VenueSeatMapRequestDto.builder()
                                .layoutJson("")
                                .build();

                mockMvc.perform(put("/api/v1/venues/{id}/seat-map", venueId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.status", is(400)))
                                .andExpect(jsonPath("$.errorCode", is("BAD_REQUEST")))
                                .andExpect(jsonPath("$.message.layoutJson").exists());
        }

        @Test
        @DisplayName("PUT /seat-map: Olmayan mekan için 404 Not Found döner")
        void saveOrUpdateSeatMap_WhenVenueNotFound_ShouldReturn404() throws Exception {
                VenueSeatMapRequestDto request = VenueSeatMapRequestDto.builder()
                                .layoutJson("{\"blocks\":[]}")
                                .build();

                given(venueSeatMapService.saveOrUpdateSeatMap(eq(venueId), any(VenueSeatMapRequestDto.class)))
                                .willThrow(new BaseException(MessageType.VENUE_NOT_FOUND, "id", venueId.toString()));

                mockMvc.perform(put("/api/v1/venues/{id}/seat-map", venueId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isNotFound())
                                .andExpect(jsonPath("$.errorCode", is("6000")));
        }

        // ─── GET /api/v1/venues/{id}/seat-map ───────────────────────────────────────

        @Test
        @DisplayName("GET /seat-map: Mevcut kroki 200 OK döner")
        void getSeatMapByVenueId_WhenExists_ShouldReturn200() throws Exception {
                given(venueSeatMapService.getSeatMapByVenueId(venueId)).willReturn(responseDto);

                mockMvc.perform(get("/api/v1/venues/{id}/seat-map", venueId))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.payload.venueId", is(venueId.toString())))
                                .andExpect(jsonPath("$.payload.layoutJson").exists());
        }

        @Test
        @DisplayName("GET /seat-map: Kroki bulunamadığında 404 Not Found döner")
        void getSeatMapByVenueId_WhenSeatMapNotFound_ShouldReturn404() throws Exception {
                given(venueSeatMapService.getSeatMapByVenueId(venueId))
                                .willThrow(new BaseException(MessageType.VENUE_SEAT_MAP_NOT_FOUND, venueId.toString()));

                mockMvc.perform(get("/api/v1/venues/{id}/seat-map", venueId))
                                .andExpect(status().isNotFound())
                                .andExpect(jsonPath("$.errorCode", is("6001")));
        }

        // ─── DELETE /api/v1/venues/{id}/seat-map ────────────────────────────────────

        @Test
        @DisplayName("DELETE /seat-map: Başarılı silme 204 No Content döner")
        void deleteSeatMapByVenueId_WhenExists_ShouldReturn204() throws Exception {
                doNothing().when(venueSeatMapService).deleteSeatMapByVenueId(venueId);

                mockMvc.perform(delete("/api/v1/venues/{id}/seat-map", venueId))
                                .andExpect(status().isNoContent());
        }

        @Test
        @DisplayName("DELETE /seat-map: Kroki bulunamadığında 404 Not Found döner")
        void deleteSeatMapByVenueId_WhenNotFound_ShouldReturn404() throws Exception {
                doThrow(new BaseException(MessageType.VENUE_SEAT_MAP_NOT_FOUND, venueId.toString()))
                                .when(venueSeatMapService).deleteSeatMapByVenueId(venueId);

                mockMvc.perform(delete("/api/v1/venues/{id}/seat-map", venueId))
                                .andExpect(status().isNotFound())
                                .andExpect(jsonPath("$.errorCode", is("6001")));
        }
}
