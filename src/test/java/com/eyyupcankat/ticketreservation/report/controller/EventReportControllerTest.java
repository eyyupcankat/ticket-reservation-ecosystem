package com.eyyupcankat.ticketreservation.report.controller;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.eyyupcankat.ticketreservation.report.dto.EventReportCreateRequestDto;
import com.eyyupcankat.ticketreservation.report.dto.EventReportResponseDto;
import com.eyyupcankat.ticketreservation.report.enums.ReportReason;
import com.eyyupcankat.ticketreservation.report.enums.ReportStatus;
import com.eyyupcankat.ticketreservation.report.service.EventReportService;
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

import java.security.Principal;
import java.time.LocalDateTime;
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
 * EventReportController MockMvc Slice Testleri.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("EventReportController MockMvc Tests")
class EventReportControllerTest {

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    @Mock
    private EventReportService eventReportService;

    @InjectMocks
    private EventReportController eventReportController;

    private UUID eventId;
    private EventReportResponseDto responseDto;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();

        mockMvc = MockMvcBuilders.standaloneSetup(eventReportController)
                .setControllerAdvice(
                        new GlobalExceptionHandler(),
                        new GlobalResponseHandler(objectMapper)
                )
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .build();

        eventId = UUID.randomUUID();

        responseDto = EventReportResponseDto.builder()
                .id(UUID.randomUUID())
                .eventId(eventId)
                .reporterId(UUID.randomUUID())
                .reason(ReportReason.ORGANIZER_FRAUD)
                .description("Suspicious organizer behavior.")
                .status(ReportStatus.PENDING)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
    }

    @Test
    @DisplayName("POST /events/{id}/reports: Geçerli şikayet ile 201 Created döner")
    void reportEvent_WithValidPayload_ShouldReturn201() throws Exception {
        EventReportCreateRequestDto request = EventReportCreateRequestDto.builder()
                .reason(ReportReason.ORGANIZER_FRAUD)
                .description("Suspicious organizer behavior.")
                .build();

        Principal mockPrincipal = () -> "user@example.com";

        given(eventReportService.reportEvent(eq(eventId), any(EventReportCreateRequestDto.class), eq("user@example.com")))
                .willReturn(responseDto);

        mockMvc.perform(post("/api/v1/events/{id}/reports", eventId)
                        .principal(mockPrincipal)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is(201)))
                .andExpect(jsonPath("$.payload.reason", is("ORGANIZER_FRAUD")))
                .andExpect(jsonPath("$.payload.status", is("PENDING")));
    }

    @Test
    @DisplayName("POST /events/{id}/reports: Null reason ile 400 Bad Request döner")
    void reportEvent_WithNullReason_ShouldReturn400() throws Exception {
        EventReportCreateRequestDto request = EventReportCreateRequestDto.builder()
                .reason(null)
                .description("Missing reason")
                .build();

        Principal mockPrincipal = () -> "user@example.com";

        mockMvc.perform(post("/api/v1/events/{id}/reports", eventId)
                        .principal(mockPrincipal)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message.reason").exists());
    }

    @Test
    @DisplayName("POST /events/{id}/reports: Mükerrer şikayette 409 Conflict döner")
    void reportEvent_WhenAlreadyReported_ShouldReturn409() throws Exception {
        EventReportCreateRequestDto request = EventReportCreateRequestDto.builder()
                .reason(ReportReason.FAKE_EVENT)
                .description("Duplicate report")
                .build();

        Principal mockPrincipal = () -> "user@example.com";

        given(eventReportService.reportEvent(eq(eventId), any(EventReportCreateRequestDto.class), eq("user@example.com")))
                .willThrow(new BaseException(MessageType.EVENT_ALREADY_REPORTED, eventId.toString()));

        mockMvc.perform(post("/api/v1/events/{id}/reports", eventId)
                        .principal(mockPrincipal)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode", is("8000")));
    }

    @Test
    @DisplayName("GET /events/{id}/reports: Sayfalı şikayet listesi ile 200 OK döner")
    void getReports_WhenExists_ShouldReturn200() throws Exception {
        given(eventReportService.getReportsByEventId(eq(eventId), any()))
                .willReturn(new PageImpl<>(List.of(responseDto), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/api/v1/events/{id}/reports", eventId)
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.content", hasSize(1)))
                .andExpect(jsonPath("$.payload.content[0].reason", is("ORGANIZER_FRAUD")));
    }

    @Test
    @DisplayName("GET /events/{id}/reports: Olmayan etkinlik için 404 Not Found döner")
    void getReports_WhenEventNotFound_ShouldReturn404() throws Exception {
        given(eventReportService.getReportsByEventId(eq(eventId), any()))
                .willThrow(new BaseException(MessageType.EVENT_NOT_FOUND, "id", eventId.toString()));

        mockMvc.perform(get("/api/v1/events/{id}/reports", eventId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode", is("3000")));
    }
}

