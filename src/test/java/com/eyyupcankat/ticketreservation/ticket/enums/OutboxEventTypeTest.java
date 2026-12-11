package com.eyyupcankat.ticketreservation.ticket.enums;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEventTypeConverter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link OutboxEventType} ve {@link OutboxEventTypeConverter} için birim testleri.
 *
 * <p>Tip-güvenli topic eşlemesini, hassas payload bayrağını ({@code AUTH_OTP_REQUESTED})
 * ve bilinmeyen olay adlarında fail-secure {@link BaseException} fırlatılmasını doğrular.
 */
class OutboxEventTypeTest {

    private final OutboxEventTypeConverter converter = new OutboxEventTypeConverter();

    @Test
    @DisplayName("Should resolve all OutboxEventType constants by eventName with exact topic and sensitivity metadata")
    void shouldResolveAllEventTypes() {
        assertThat(OutboxEventType.fromEventName("TicketPurchasedEvent"))
                .isEqualTo(OutboxEventType.TICKET_PURCHASED);
        assertThat(OutboxEventType.TICKET_PURCHASED.getTopicName()).isEqualTo("ticket-purchased");
        assertThat(OutboxEventType.TICKET_PURCHASED.isSensitivePayload()).isFalse();

        assertThat(OutboxEventType.fromEventName("TicketRefundRequestedEvent"))
                .isEqualTo(OutboxEventType.TICKET_REFUND_REQUESTED);
        assertThat(OutboxEventType.TICKET_REFUND_REQUESTED.getTopicName()).isEqualTo("ticket-refund-requested");
        assertThat(OutboxEventType.TICKET_REFUND_REQUESTED.isSensitivePayload()).isFalse();

        assertThat(OutboxEventType.fromEventName("TicketRefundedEvent"))
                .isEqualTo(OutboxEventType.TICKET_REFUNDED);
        assertThat(OutboxEventType.TICKET_REFUNDED.getTopicName()).isEqualTo("ticket-refunded");
        assertThat(OutboxEventType.TICKET_REFUNDED.isSensitivePayload()).isFalse();

        assertThat(OutboxEventType.fromEventName("AuthOtpRequestedEvent"))
                .isEqualTo(OutboxEventType.AUTH_OTP_REQUESTED);
        assertThat(OutboxEventType.AUTH_OTP_REQUESTED.getTopicName()).isEqualTo("auth-otp-requested");
        assertThat(OutboxEventType.AUTH_OTP_REQUESTED.isSensitivePayload()).isTrue();

        assertThat(OutboxEventType.fromEventName("RefundSurgeAlertEvent"))
                .isEqualTo(OutboxEventType.REFUND_SURGE_ALERT);
        assertThat(OutboxEventType.REFUND_SURGE_ALERT.getTopicName()).isEqualTo("refund-surge-alert");
        assertThat(OutboxEventType.REFUND_SURGE_ALERT.isSensitivePayload()).isFalse();

        assertThat(OutboxEventType.fromEventName("PaymentCompensationFailedEvent"))
                .isEqualTo(OutboxEventType.PAYMENT_COMPENSATION_FAILED);
        assertThat(OutboxEventType.PAYMENT_COMPENSATION_FAILED.getTopicName()).isEqualTo("payment-compensation-failed");
        assertThat(OutboxEventType.PAYMENT_COMPENSATION_FAILED.isSensitivePayload()).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "UnknownEvent", "TICKET_PURCHASED"})
    @DisplayName("Should fail-secure with UNKNOWN_OUTBOX_EVENT_TYPE when eventName is null, blank, or unsupported")
    void shouldThrowBaseExceptionForUnknownEventName(String invalidEventName) {
        assertThatThrownBy(() -> OutboxEventType.fromEventName(invalidEventName))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> {
                    BaseException baseException = (BaseException) ex;
                    assertThat(baseException.getMessageType()).isEqualTo(MessageType.UNKNOWN_OUTBOX_EVENT_TYPE);
                });
    }

    @Test
    @DisplayName("Should convert OutboxEventType to database column and back null-safely")
    void shouldConvertBetweenEnumAndDatabaseColumn() {
        assertThat(converter.convertToDatabaseColumn(OutboxEventType.AUTH_OTP_REQUESTED))
                .isEqualTo("AuthOtpRequestedEvent");
        assertThat(converter.convertToDatabaseColumn(null)).isNull();

        assertThat(converter.convertToEntityAttribute("AuthOtpRequestedEvent"))
                .isEqualTo(OutboxEventType.AUTH_OTP_REQUESTED);
        assertThat(converter.convertToEntityAttribute(null)).isNull();
    }

    @Test
    @DisplayName("Should fail-secure in converter when database contains unknown event_type value")
    void shouldFailSecureInConverterOnUnknownDatabaseValue() {
        assertThatThrownBy(() -> converter.convertToEntityAttribute("CorruptedLegacyEvent"))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> {
                    BaseException baseException = (BaseException) ex;
                    assertThat(baseException.getMessageType()).isEqualTo(MessageType.UNKNOWN_OUTBOX_EVENT_TYPE);
                });
    }
}
