package com.eyyupcankat.ticketreservation.common.response;

import com.eyyupcankat.ticketreservation.common.exception.ApiError;
import com.eyyupcankat.ticketreservation.common.exception.GlobalExceptionHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;

import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GlobalResponseHandlerTest {

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        GlobalExceptionHandler exceptionHandler = new GlobalExceptionHandler();
        GlobalResponseHandler responseHandler = new GlobalResponseHandler(objectMapper);

        mockMvc = MockMvcBuilders.standaloneSetup(new TestResponseController())
                .setControllerAdvice(exceptionHandler, responseHandler)
                .build();
    }

    @Test
    @DisplayName("Should automatically wrap standard Object response in ControllerResponse")
    void shouldWrapStandardObjectResponse() throws Exception {
        mockMvc.perform(get("/test/response/object"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.name", is("Sample Event")))
                .andExpect(jsonPath("$.payload.capacity", is(50000)))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @DisplayName("Should extract correct HTTP status when custom status like CREATED 201 is returned")
    void shouldExtractCustomHttpStatus() throws Exception {
        mockMvc.perform(get("/test/response/created"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is(201)))
                .andExpect(jsonPath("$.payload.name", is("Created Venue")))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @DisplayName("Should safely handle String return type and serialize wrapped ControllerResponse to JSON")
    void shouldHandleStringReturnTypeWithoutClassCastException() throws Exception {
        mockMvc.perform(get("/test/response/string"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload", is("Hello World")))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @DisplayName("Should not double-wrap if response is already ApiError")
    void shouldBypassWrappingIfAlreadyApiError() throws Exception {
        mockMvc.perform(get("/test/response/api-error"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.errorCode", is("CUSTOM_ERROR")))
                .andExpect(jsonPath("$.message", is("Custom error message")))
                .andExpect(jsonPath("$.payload").doesNotExist());
    }

    @Test
    @DisplayName("Should not double-wrap if response is already ControllerResponse")
    void shouldBypassWrappingIfAlreadyControllerResponse() throws Exception {
        mockMvc.perform(get("/test/response/already-wrapped"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is(200)))
                .andExpect(jsonPath("$.payload.name", is("Pre-wrapped")))
                .andExpect(jsonPath("$.payload.payload").doesNotExist());
    }

    @Test
    @DisplayName("Should not wrap void return types")
    void shouldNotWrapVoidReturnType() throws Exception {
        mockMvc.perform(get("/test/response/void"))
                .andExpect(status().isOk())
                .andExpect(content().string(""));
    }

    @RestController
    @RequestMapping("/test/response")
    static class TestResponseController {

        @GetMapping("/object")
        public SampleDto getObject() {
            return new SampleDto("Sample Event", 50000);
        }

        @GetMapping("/created")
        @ResponseStatus(HttpStatus.CREATED)
        public SampleDto getCreated() {
            return new SampleDto("Created Venue", 1000);
        }

        @GetMapping("/string")
        public String getString() {
            return "Hello World";
        }

        @GetMapping("/api-error")
        @ResponseStatus(HttpStatus.BAD_REQUEST)
        public ApiError<String> getApiError() {
            return ApiError.<String>builder()
                    .status(400)
                    .errorCode("CUSTOM_ERROR")
                    .message("Custom error message")
                    .timestamp(LocalDateTime.now())
                    .build();
        }

        @GetMapping("/already-wrapped")
        public ControllerResponse<SampleDto> getAlreadyWrapped() {
            return ControllerResponse.ok(new SampleDto("Pre-wrapped", 500));
        }

        @GetMapping("/void")
        public void getVoid() {
        }
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    static class SampleDto {
        private String name;
        private int capacity;
    }
}
