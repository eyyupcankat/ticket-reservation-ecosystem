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
import org.springframework.security.authentication.BadCredentialsException;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class AuthEntryPointJwtTest {

    private AuthEntryPointJwt authEntryPointJwt;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new JacksonConfig().objectMapper();
        authEntryPointJwt = new AuthEntryPointJwt(objectMapper);
    }

    @Test
    @DisplayName("Should return 401 Unauthorized with standard ApiError JSON payload")
    void shouldReturn401WithStandardApiErrorPayload() throws IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/v1/tickets/purchase");
        MockHttpServletResponse response = new MockHttpServletResponse();
        BadCredentialsException authException = new BadCredentialsException("Bad credentials");

        authEntryPointJwt.commence(request, response, authException);

        assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_UNAUTHORIZED);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);

        String jsonResponse = response.getContentAsString();
        JsonNode rootNode = objectMapper.readTree(jsonResponse);

        assertThat(rootNode.get("status").asInt()).isEqualTo(401);
        assertThat(rootNode.get("errorCode").asText()).isEqualTo("1006");
        assertThat(rootNode.get("message").asText()).isEqualTo("Full authentication is required to access this resource.");
        assertThat(rootNode.get("path").asText()).isEqualTo("/api/v1/tickets/purchase");
        assertThat(rootNode.get("timestamp")).isNotNull();
        assertThat(rootNode.get("hostName")).isNotNull();
    }
}

