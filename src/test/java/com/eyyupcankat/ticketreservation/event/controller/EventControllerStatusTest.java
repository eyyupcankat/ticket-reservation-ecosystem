package com.eyyupcankat.ticketreservation.event.controller;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.eyyupcankat.ticketreservation.event.dto.EventResponseDto;
import com.eyyupcankat.ticketreservation.event.dto.EventStatusChangeRequestDto;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.UUID;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
@DisplayName("EventController Status Transition Web Slice Tests")
class EventControllerStatusTest {

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    @Mock
    private EventService eventService;

    @InjectMocks
    private EventController eventController;

    private UUID eventId;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        mockMvc = MockMvcBuilders.standaloneSetup(eventController)
                .setControllerAdvice(
                        new GlobalExceptionHandler(),
                        new GlobalResponseHandler(objectMapper)
                )
                .build();

        eventId = UUID.randomUUID();
    }

    @Test
    @DisplayName("PATCH /events/{id}/status: Valid transition returns 200 OK")
    void shouldReturn200WhenTransitionIsValid() throws Exception {
        EventStatusChangeRequestDto request = EventStatusChangeRequestDto.builder()
                .targetStatus(EventStatus.PUBLISHED)
                .reason("Event ready")
                .build();

        EventResponseDto response = EventResponseDto.builder()
                .id(eventId)
                .status(EventStatus.PUBLISHED)
                .build();

        given(eventService.updateEventStatus(eq(eventId), any(EventStatusChangeRequestDto.class)))
                .willReturn(response);

        mockMvc.perform(patch("/api/v1/events/{id}/status", eventId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.status", is("PUBLISHED")));
    }

    @Test
    @DisplayName("PATCH /events/{id}/status: Invalid state transition returns 400 Bad Request")
    void shouldReturn400WhenTransitionIsInvalid() throws Exception {
        EventStatusChangeRequestDto request = EventStatusChangeRequestDto.builder()
                .targetStatus(EventStatus.COMPLETED)
                .build();

        given(eventService.updateEventStatus(eq(eventId), any(EventStatusChangeRequestDto.class)))
                .willThrow(new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, EventStatus.DRAFT, EventStatus.COMPLETED));

        mockMvc.perform(patch("/api/v1/events/{id}/status", eventId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("3003")));
    }

    @Test
    @DisplayName("PATCH /events/{id}/status: Resume attempt without Admin permission returns 403 Forbidden")
    void shouldReturn403WhenResumeAttemptFailsAuthorization() throws Exception {
        EventStatusChangeRequestDto request = EventStatusChangeRequestDto.builder()
                .targetStatus(EventStatus.PUBLISHED)
                .build();

        given(eventService.updateEventStatus(eq(eventId), any(EventStatusChangeRequestDto.class)))
                .willThrow(new BaseException(MessageType.ACCESS_DENIED));

        mockMvc.perform(patch("/api/v1/events/{id}/status", eventId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode", is("1005")));
    }

    @Test
    @DisplayName("PATCH /events/{id}/status: Missing targetStatus returns 400 Validation Error")
    void shouldReturn400WhenTargetStatusIsNull() throws Exception {
        mockMvc.perform(patch("/api/v1/events/{id}/status", eventId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }
}

