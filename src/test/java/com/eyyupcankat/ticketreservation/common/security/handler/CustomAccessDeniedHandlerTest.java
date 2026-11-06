package com.eyyupcankat.ticketreservation.common.security.handler;

import com.eyyupcankat.ticketreservation.common.config.JacksonConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class CustomAccessDeniedHandlerTest {

    private CustomAccessDeniedHandler customAccessDeniedHandler;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new JacksonConfig().objectMapper();
        customAccessDeniedHandler = new CustomAccessDeniedHandler(objectMapper);
    }

    @Test
    @DisplayName("Should return 403 Forbidden with standard ApiError JSON payload")
    void shouldReturn403WithStandardApiErrorPayload() throws IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/v1/admin/users");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AccessDeniedException accessDeniedException = new AccessDeniedException("Access is denied");

        customAccessDeniedHandler.handle(request, response, accessDeniedException);

        assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_FORBIDDEN);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);

        String jsonResponse = response.getContentAsString();
        JsonNode rootNode = objectMapper.readTree(jsonResponse);

        assertThat(rootNode.get("status").asInt()).isEqualTo(403);
        assertThat(rootNode.get("errorCode").asText()).isEqualTo("1005");
        assertThat(rootNode.get("message").asText()).isEqualTo("You do not have permission to access this resource.");
        assertThat(rootNode.get("path").asText()).isEqualTo("/api/v1/admin/users");
        assertThat(rootNode.get("timestamp")).isNotNull();
        assertThat(rootNode.get("hostName")).isNotNull();
    }
}

