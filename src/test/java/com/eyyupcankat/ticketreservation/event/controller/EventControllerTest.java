package com.eyyupcankat.ticketreservation.event.controller;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.eyyupcankat.ticketreservation.event.dto.EventCreateRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventFilterRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventMetadataDto;
import com.eyyupcankat.ticketreservation.event.dto.EventResponseDto;
import com.eyyupcankat.ticketreservation.event.dto.EventStatusChangeRequestDto;
import com.eyyupcankat.ticketreservation.event.dto.EventUpdateRequestDto;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.service.EventService;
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
 * EventController MockMvc Slice Testleri.
 *
 * <p>Kritik senaryolar:
 * - Cross-field venue validation (@AssertTrue)
 * - @Future tarih doğrulaması
 * - CANCELLED etkinlik statü güncellemesi engelleme
 * - Enum query parameter çözümleme
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("EventController MockMvc Tests")
class EventControllerTest {

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    @Mock
    private EventService eventService;

    @InjectMocks
    private EventController eventController;

    private UUID eventId;
    private UUID organizerId;
    private UUID venueId;
    private EventResponseDto eventResponseDto;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();

        mockMvc = MockMvcBuilders.standaloneSetup(eventController)
                .setControllerAdvice(
                        new GlobalExceptionHandler(),
                        new GlobalResponseHandler(objectMapper)
                )
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .build();

        eventId = UUID.randomUUID();
        organizerId = UUID.randomUUID();
        venueId = UUID.randomUUID();

        eventResponseDto = EventResponseDto.builder()
                .id(eventId)
                .userId(organizerId)
                .name("Rock Concert")
                .venueName("Zorlu PSM")
                .venueAddress("Istanbul")
                .date(LocalDateTime.now().plusDays(10))
                .status(EventStatus.DRAFT)
                .build();
    }

    // ─── POST /api/v1/events ─────────────────────────────────────────────────────

    @Test
    @DisplayName("POST /events: Geçerli payload ile 201 döner")
    void createEvent_WithValidPayload_ShouldReturn201() throws Exception {
        EventCreateRequestDto request = EventCreateRequestDto.builder()
                .userId(organizerId)
                .venueId(UUID.randomUUID())
                .name("Rock Concert")
                .date(LocalDateTime.now().plusDays(10))
                .endDate(LocalDateTime.now().plusDays(10).plusHours(3))
                .build();

        given(eventService.createEvent(any())).willReturn(eventResponseDto);

        mockMvc.perform(post("/api/v1/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is(201)))
                .andExpect(jsonPath("$.payload.name", is("Rock Concert")))
                .andExpect(jsonPath("$.payload.status", is("DRAFT")));
    }

    @Test
    @DisplayName("POST /events: Blank event name ile 400 döner")
    void createEvent_WithBlankName_ShouldReturn400() throws Exception {
        EventCreateRequestDto request = EventCreateRequestDto.builder()
                .userId(organizerId)
                .venueId(UUID.randomUUID())
                .name("")
                .date(LocalDateTime.now().plusDays(10))
                .build();

        mockMvc.perform(post("/api/v1/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message.name").exists());
    }

    @Test
    @DisplayName("POST /events: Venue bilgisi eksikse @NotNull ile 400 döner")
    void createEvent_WithoutVenueInfo_ShouldReturn400() throws Exception {
        EventCreateRequestDto request = EventCreateRequestDto.builder()
                .userId(organizerId)
                .name("Test Event")
                .date(LocalDateTime.now().plusDays(10))
                .build();

        mockMvc.perform(post("/api/v1/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message.venueId").exists());
    }

    @Test
    @DisplayName("POST /events: Null userId ile 400 döner")
    void createEvent_WithNullUserId_ShouldReturn400() throws Exception {
        EventCreateRequestDto request = EventCreateRequestDto.builder()
                .venueId(UUID.randomUUID())
                .name("Test Event")
                .date(LocalDateTime.now().plusDays(10))
                .build();

        mockMvc.perform(post("/api/v1/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message.userId").exists());
    }

    @Test
    @DisplayName("POST /events: Bitiş tarihi başlangıçtan önce ise @AssertTrue ile 400 döner")
    void createEvent_WhenEndDateBeforeStartDate_ShouldReturn400() throws Exception {
        LocalDateTime start = LocalDateTime.now().plusDays(10);
        EventCreateRequestDto request = EventCreateRequestDto.builder()
                .userId(organizerId)
                .venueId(UUID.randomUUID())
                .name("Cross-field Validation Event")
                .date(start)
                .endDate(start.minusHours(2)) // Bitiş başlangıçtan önce!
                .build();

        mockMvc.perform(post("/api/v1/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /events: Bitiş tarihi null ise @NotNull ile 400 döner")
    void createEvent_WithoutEndDate_ShouldReturn400() throws Exception {
        EventCreateRequestDto request = EventCreateRequestDto.builder()
                .userId(organizerId)
                .venueId(UUID.randomUUID())
                .name("Null EndDate Event")
                .date(LocalDateTime.now().plusDays(10))
                .endDate(null)
                .build();

        mockMvc.perform(post("/api/v1/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message.endDate").exists());
    }

    // ─── GET /api/v1/events/{id} ─────────────────────────────────────────────────

    @Test
    @DisplayName("GET /events/{id}: Mevcut etkinlik 200 döner")
    void getEventById_WhenExists_ShouldReturn200() throws Exception {
        given(eventService.getEventById(eventId)).willReturn(eventResponseDto);

        mockMvc.perform(get("/api/v1/events/{id}", eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.name", is("Rock Concert")));
    }

    @Test
    @DisplayName("GET /events/{id}: Olmayan etkinlik 404 döner")
    void getEventById_WhenNotFound_ShouldReturn404() throws Exception {
        given(eventService.getEventById(eventId))
                .willThrow(new BaseException(MessageType.EVENT_NOT_FOUND, "id", eventId.toString()));

        mockMvc.perform(get("/api/v1/events/{id}", eventId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("3000")));
    }

    // ─── GET /api/v1/events ──────────────────────────────────────────────────────

    @Test
    @DisplayName("GET /events: Sayfalı etkinlik listesi döner")
    void getAllEvents_ShouldReturnPagedResponse() throws Exception {
        given(eventService.searchEvents(any(), any()))
                .willReturn(new PageImpl<>(List.of(eventResponseDto), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/api/v1/events").param("page", "0").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.content", hasSize(1)))
                .andExpect(jsonPath("$.payload.totalElements", is(1)));
    }

    @Test
    @DisplayName("GET /events: Dinamik filtre parametreleri ile sayfalı liste döner")
    void getAllEvents_WithFilters_ShouldReturnFilteredPagedResponse() throws Exception {
        given(eventService.searchEvents(any(EventFilterRequestDto.class), any()))
                .willReturn(new PageImpl<>(List.of(eventResponseDto), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/api/v1/events")
                        .param("name", "Rock")
                        .param("venueName", "KucukCiftlik")
                        .param("status", "PUBLISHED")
                        .param("isVerified", "true")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.content", hasSize(1)))
                .andExpect(jsonPath("$.payload.totalElements", is(1)));
    }

    // ─── GET /api/v1/events?status=... ──────────────────────────────────────────

    @Test
    @DisplayName("GET /events?status=...: Statüye göre filtrelenmiş etkinlik listesi döner")
    void getEventsByStatus_ShouldReturnFilteredPage() throws Exception {
        given(eventService.searchEvents(any(EventFilterRequestDto.class), any()))
                .willReturn(new PageImpl<>(List.of(eventResponseDto), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/api/v1/events")
                        .param("status", "PUBLISHED")
                        .param("page", "0").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.content", hasSize(1)));
    }

    // ─── PATCH /api/v1/events/{id}/status ────────────────────────────────────────

    @Test
    @DisplayName("PATCH /events/{id}/status: DRAFT → PUBLISHED başarılı 200 döner")
    void updateEventStatus_ShouldReturn200() throws Exception {
        EventResponseDto updated = EventResponseDto.builder()
                .id(eventId)
                .name("Rock Concert")
                .status(EventStatus.PUBLISHED)
                .build();

        given(eventService.updateEventStatus(eq(eventId), any(EventStatusChangeRequestDto.class))).willReturn(updated);

        mockMvc.perform(patch("/api/v1/events/{id}/status", eventId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStatus\":\"PUBLISHED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.status", is("PUBLISHED")));
    }

    @Test
    @DisplayName("PATCH /events/{id}/status: CANCELLED etkinlik değiştirilemez → 400 döner")
    void updateEventStatus_WhenCancelled_ShouldReturn400() throws Exception {
        given(eventService.updateEventStatus(eq(eventId), any(EventStatusChangeRequestDto.class)))
                .willThrow(new BaseException(MessageType.EVENT_ALREADY_CANCELLED, eventId.toString()));

        mockMvc.perform(patch("/api/v1/events/{id}/status", eventId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStatus\":\"PUBLISHED\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("3002")));
    }

    // ─── DELETE /api/v1/events/{id} ──────────────────────────────────────────────

    @Test
    @DisplayName("DELETE /events/{id}: Başarılı silme 204 döner")
    void deleteEvent_WhenExists_ShouldReturn204() throws Exception {
        doNothing().when(eventService).deleteEvent(eventId);

        mockMvc.perform(delete("/api/v1/events/{id}", eventId))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("DELETE /events/{id}: Olmayan etkinlik 404 döner")
    void deleteEvent_WhenNotFound_ShouldReturn404() throws Exception {
        doThrow(new BaseException(MessageType.EVENT_NOT_FOUND, "id", eventId.toString()))
                .when(eventService).deleteEvent(eventId);

        mockMvc.perform(delete("/api/v1/events/{id}", eventId))
                .andExpect(status().isNotFound());
    }

    // ─── PATCH /api/v1/events/{id}/verify ────────────────────────────────────────

    @Test
    @DisplayName("PATCH /events/{id}/verify: Etkinlik başarıyla onaylanır ve 200 döner")
    void verifyEvent_WhenExists_ShouldReturn200() throws Exception {
        EventResponseDto verifiedDto = EventResponseDto.builder()
                .id(eventId)
                .name("Rock Concert")
                .isVerified(true)
                .build();

        given(eventService.verifyEvent(eventId)).willReturn(verifiedDto);

        mockMvc.perform(patch("/api/v1/events/{id}/verify", eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.id", is(eventId.toString())))
                .andExpect(jsonPath("$.payload.isVerified", is(true)));
    }

    @Test
    @DisplayName("PATCH /events/{id}/verify: Olmayan etkinlik ile 404 döner")
    void verifyEvent_WhenNotFound_ShouldReturn404() throws Exception {
        given(eventService.verifyEvent(eventId))
                .willThrow(new BaseException(MessageType.EVENT_NOT_FOUND, "id", eventId.toString()));

        mockMvc.perform(patch("/api/v1/events/{id}/verify", eventId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("3000")));
    }

    // ─── PUT /api/v1/events/{id} ─────────────────────────────────────────────────

    @Test
    @DisplayName("PUT /events/{id}: Geçerli payload ile 200 döner")
    void updateEvent_WithValidPayload_ShouldReturn200() throws Exception {
        EventUpdateRequestDto request = EventUpdateRequestDto.builder()
                .name("Updated Rock Festival")
                .date(LocalDateTime.now().plusDays(10))
                .endDate(LocalDateTime.now().plusDays(10).plusHours(3))
                .venueId(venueId)
                .eventDetails(EventMetadataDto.builder().artists(List.of("Metallica")).build())
                .build();

        EventResponseDto updatedDto = EventResponseDto.builder()
                .id(eventId)
                .name("Updated Rock Festival")
                .date(request.getDate())
                .venueName("Zorlu PSM")
                .venueAddress("Istanbul")
                .build();

        given(eventService.updateEvent(eq(eventId), any(EventUpdateRequestDto.class))).willReturn(updatedDto);

        mockMvc.perform(put("/api/v1/events/{id}", eventId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.name", is("Updated Rock Festival")))
                .andExpect(jsonPath("$.payload.venueName", is("Zorlu PSM")));
    }

    @Test
    @DisplayName("PUT /events/{id}: Geçersiz/geçmiş tarih ile 400 döner")
    void updateEvent_WithPastDate_ShouldReturn400() throws Exception {
        EventUpdateRequestDto request = EventUpdateRequestDto.builder()
                .name("Updated Rock Festival")
                .date(LocalDateTime.now().minusDays(1))
                .venueId(venueId)
                .build();

        mockMvc.perform(put("/api/v1/events/{id}", eventId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("PUT /events/{id}: Olmayan etkinlik ile 404 döner")
    void updateEvent_WhenNotFound_ShouldReturn404() throws Exception {
        LocalDateTime start = LocalDateTime.now().plusDays(10);
        EventUpdateRequestDto request = EventUpdateRequestDto.builder()
                .name("Updated Rock Festival")
                .date(start)
                .endDate(start.plusHours(3))
                .venueId(venueId)
                .build();

        given(eventService.updateEvent(eq(eventId), any(EventUpdateRequestDto.class)))
                .willThrow(new BaseException(MessageType.EVENT_NOT_FOUND, "id", eventId.toString()));

        mockMvc.perform(put("/api/v1/events/{id}", eventId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("3000")));
    }
}

