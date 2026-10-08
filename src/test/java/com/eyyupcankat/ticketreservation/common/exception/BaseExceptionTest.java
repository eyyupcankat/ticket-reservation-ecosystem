package com.eyyupcankat.ticketreservation.common.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class BaseExceptionTest {

    @Test
    @DisplayName("Should create BaseException from MessageType without args")
    void shouldCreateBaseExceptionWithoutArgs() {
        BaseException exception = new BaseException(MessageType.GENERAL_EXCEPTION);

        assertThat(exception.getMessageType()).isEqualTo(MessageType.GENERAL_EXCEPTION);
        assertThat(exception.getMessage())
                .isEqualTo("An unexpected error occurred. Please try again later.");
        assertThat(exception.getErrorMessage().getFormattedMessage())
                .isEqualTo("An unexpected error occurred. Please try again later.");
        assertThat(exception.getMessageType().getHttpStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    @DisplayName("Should create BaseException from MessageType with dynamic args")
    void shouldCreateBaseExceptionWithArgs() {
        BaseException exception = new BaseException(MessageType.SEAT_NOT_FOUND, "code", "A-12");

        assertThat(exception.getMessageType()).isEqualTo(MessageType.SEAT_NOT_FOUND);
        assertThat(exception.getMessage())
                .isEqualTo("Seat with code 'A-12' was not found.");
        assertThat(exception.getMessageType().getHttpStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(exception.getMessageType().getCode()).isEqualTo("4000");
    }

    @Test
    @DisplayName("Should create BaseException from ErrorMessage object directly")
    void shouldCreateBaseExceptionFromErrorMessage() {
        ErrorMessage errorMessage = new ErrorMessage(MessageType.PAYMENT_FAILED, "TICK-100", "Insufficient balance");
        BaseException exception = new BaseException(errorMessage);

        assertThat(exception.getMessageType()).isEqualTo(MessageType.PAYMENT_FAILED);
        assertThat(exception.getMessage())
                .isEqualTo("Payment processing failed for ticket 'TICK-100'. Reason: Insufficient balance.");
        assertThat(exception.getErrorMessage()).isEqualTo(errorMessage);
    }
}
