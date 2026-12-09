package com.eyyupcankat.ticketreservation.common.exception;

import com.eyyupcankat.ticketreservation.common.response.GlobalResponseHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.client.RedisException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        GlobalExceptionHandler exceptionHandler = new GlobalExceptionHandler();
        GlobalResponseHandler responseHandler = new GlobalResponseHandler(objectMapper);

        mockMvc = MockMvcBuilders.standaloneSetup(new TestExceptionController())
                .setControllerAdvice(exceptionHandler, responseHandler)
                .build();
    }

    @Test
    @DisplayName("Should handle BaseException and return standard ApiError")
    void shouldHandleBaseException() throws Exception {
        mockMvc.perform(get("/test/exception/base"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status", is(404)))
                .andExpect(jsonPath("$.errorCode", is("2000")))
                .andExpect(jsonPath("$.message", is("User with id 'usr-123' was not found.")))
                .andExpect(jsonPath("$.path", is("/test/exception/base")))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.hostName").exists());
    }

    @Test
    @DisplayName("Should handle MethodArgumentNotValidException and return field validation errors")
    void shouldHandleValidationException() throws Exception {
        TestDto invalidDto = new TestDto();
        invalidDto.setName(""); // Invalid Blank

        mockMvc.perform(post("/test/exception/validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidDto)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.errorCode", is("BAD_REQUEST")))
                .andExpect(jsonPath("$.message.name", contains("Name cannot be blank")))
                .andExpect(jsonPath("$.path", is("/test/exception/validation")));
    }

    @Test
    @DisplayName("Should handle HttpMessageNotReadableException for malformed JSON")
    void shouldHandleMalformedJsonException() throws Exception {
        String malformedJson = "{ \"name\": ";

        mockMvc.perform(post("/test/exception/validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(malformedJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.errorCode", is("BAD_REQUEST")))
                .andExpect(jsonPath("$.path", is("/test/exception/validation")));
    }

    @Test
    @DisplayName("Should handle DataIntegrityViolationException and return 409 Conflict")
    void shouldHandleDataIntegrityViolationException() throws Exception {
        mockMvc.perform(get("/test/exception/data-integrity"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status", is(409)))
                .andExpect(jsonPath("$.errorCode", is("1002")))
                .andExpect(jsonPath("$.message", containsString("duplicate key value violates unique constraint")));
    }

    @Test
    @DisplayName("Should handle ObjectOptimisticLockingFailureException and return 409 Conflict")
    void shouldHandleOptimisticLockException() throws Exception {
        mockMvc.perform(get("/test/exception/optimistic-lock"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status", is(409)))
                .andExpect(jsonPath("$.errorCode", is("4004")))
                .andExpect(jsonPath("$.message", containsString("A concurrent modification conflict occurred")));
    }

    @Test
    @DisplayName("Should handle MethodArgumentTypeMismatchException and return 400 Bad Request")
    void shouldHandleTypeMismatchException() throws Exception {
        mockMvc.perform(get("/test/exception/type-mismatch").param("id", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.errorCode", is("BAD_REQUEST")))
                .andExpect(jsonPath("$.message", is("Parameter 'id' should be of type 'Long'")));
    }

    @Test
    @DisplayName("Should handle unhandled generic Exception and return 500 Internal Server Error")
    void shouldHandleUnhandledGenericException() throws Exception {
        mockMvc.perform(get("/test/exception/unhandled"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status", is(500)))
                .andExpect(jsonPath("$.errorCode", is("1000")))
                .andExpect(jsonPath("$.message", is("An unexpected error occurred. Please try again later.")));
    }

    @Test
    @DisplayName("Should handle AccessDeniedException and return standard 403 ApiError")
    void shouldHandleAccessDeniedException() throws Exception {
        mockMvc.perform(get("/test/exception/access-denied"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status", is(403)))
                .andExpect(jsonPath("$.errorCode", is("1005")))
                .andExpect(jsonPath("$.message", is("You do not have permission to access this resource.")))
                .andExpect(jsonPath("$.path", is("/test/exception/access-denied")));
    }

    @Test
    @DisplayName("Should handle AuthenticationException and return standard 401 ApiError")
    void shouldHandleAuthenticationException() throws Exception {
        mockMvc.perform(get("/test/exception/authentication"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status", is(401)))
                .andExpect(jsonPath("$.errorCode", is("1006")))
                .andExpect(jsonPath("$.message", is("Full authentication is required to access this resource.")))
                .andExpect(jsonPath("$.path", is("/test/exception/authentication")));
    }

    @Test
    @DisplayName("Should handle RedisException and return standard 503 Service Unavailable ApiError")
    void shouldHandleRedisException() throws Exception {
        mockMvc.perform(get("/test/exception/redis"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status", is(503)))
                .andExpect(jsonPath("$.errorCode", is("1021")))
                .andExpect(jsonPath("$.message", is("Service is temporarily unavailable. Please try again later.")))
                .andExpect(jsonPath("$.path", is("/test/exception/redis")))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.hostName").exists());
    }

    @RestController
    @RequestMapping("/test/exception")
    static class TestExceptionController {

        @GetMapping("/base")
        public void throwBaseException() {
            throw new BaseException(MessageType.USER_NOT_FOUND, "id", "usr-123");
        }

        @PostMapping("/validation")
        public void throwValidationException(@Valid @RequestBody TestDto dto) {
        }

        @GetMapping("/data-integrity")
        public void throwDataIntegrity() {
            throw new DataIntegrityViolationException("duplicate key value violates unique constraint");
        }

        @GetMapping("/optimistic-lock")
        public void throwOptimisticLock() {
            throw new ObjectOptimisticLockingFailureException("Seat", "seat-123");
        }

        @GetMapping("/type-mismatch")
        public void throwTypeMismatch(@RequestParam("id") Long id) {
        }

        @GetMapping("/unhandled")
        public void throwUnhandled() {
            throw new RuntimeException("Unexpected database connection crash");
        }

        @GetMapping("/access-denied")
        public void throwAccessDenied() {
            throw new org.springframework.security.access.AccessDeniedException("User is not authorized for this resource");
        }

        @GetMapping("/authentication")
        public void throwAuthentication() {
            throw new org.springframework.security.authentication.BadCredentialsException("Invalid credentials provided");
        }

        @GetMapping("/redis")
        public void throwRedisException() {
            throw new RedisException("Unable to connect to Redis server: localhost:6379");
        }
    }

    @Data
    static class TestDto {
        @NotBlank(message = "Name cannot be blank")
        private String name;
    }
}
