package com.eyyupcankat.ticketreservation.common.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class ErrorMessageTest {

    @Test
    @DisplayName("Should return raw message when no arguments are provided")
    void shouldReturnRawMessageWhenNoArgsProvided() {
        ErrorMessage errorMessage = new ErrorMessage(MessageType.GENERAL_EXCEPTION);

        assertThat(errorMessage.getMessageType()).isEqualTo(MessageType.GENERAL_EXCEPTION);
        assertThat(errorMessage.getFormattedMessage())
                .isEqualTo("An unexpected error occurred. Please try again later.");
    }

    @Test
    @DisplayName("Should return formatted message when dynamic arguments are provided")
    void shouldReturnFormattedMessageWhenArgsProvided() {
        ErrorMessage errorMessage = new ErrorMessage(MessageType.USER_NOT_FOUND, "email", "test@example.com");

        assertThat(errorMessage.getMessageType()).isEqualTo(MessageType.USER_NOT_FOUND);
        assertThat(errorMessage.getMessageType().getHttpStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(errorMessage.getMessageType().getCode()).isEqualTo("2000");
        assertThat(errorMessage.getFormattedMessage())
                .isEqualTo("User with email 'test@example.com' was not found.");
    }

    @Test
    @DisplayName("Should handle null args array gracefully")
    void shouldHandleNullArgsGracefully() {
        ErrorMessage errorMessage = new ErrorMessage(MessageType.GENERAL_EXCEPTION, (Object[]) null);

        assertThat(errorMessage.getFormattedMessage())
                .isEqualTo("An unexpected error occurred. Please try again later.");
    }
}
