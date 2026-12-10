package com.eyyupcankat.ticketreservation.ticket.entity;

import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link OutboxEvent} entity sınıfının builder, getter ve {@code @PrePersist} varsayılan değer
 * davranışlarını doğrulayan birim testleri.
 */
@DisplayName("OutboxEvent Entity Unit Tests")
class OutboxEventTest {

    @Test
    @DisplayName("Builder and getters should work as expected with OutboxEventType, Instant and poller fields")
    void outboxEvent_ShouldConstructCorrectly() {
        UUID eventId = UUID.randomUUID();
        UUID aggregateId = UUID.randomUUID();
        Instant now = Instant.now();

        OutboxEvent event = OutboxEvent.builder()
                .id(eventId)
                .aggregateType("TICKET")
                .aggregateId(aggregateId)
                .eventType(OutboxEventType.TICKET_PURCHASED)
                .payloadJson("{\"ticketId\":\"" + aggregateId + "\"}")
                .status(OutboxStatus.PENDING)
                .priority(10)
                .retryCount(2)
                .nextRetryAt(now.plusSeconds(15))
                .lastError("Temporary broker timeout")
                .processedAt(now)
                .createdAt(now.minusSeconds(60))
                .build();

        assertThat(event.getId()).isEqualTo(eventId);
        assertThat(event.getAggregateType()).isEqualTo("TICKET");
        assertThat(event.getAggregateId()).isEqualTo(aggregateId);
        assertThat(event.getEventType()).isEqualTo(OutboxEventType.TICKET_PURCHASED);
        assertThat(event.getPayloadJson()).contains(aggregateId.toString());
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(event.getPriority()).isEqualTo(10);
        assertThat(event.getRetryCount()).isEqualTo(2);
        assertThat(event.getNextRetryAt()).isEqualTo(now.plusSeconds(15));
        assertThat(event.getLastError()).isEqualTo("Temporary broker timeout");
        assertThat(event.getProcessedAt()).isEqualTo(now);
        assertThat(event.getCreatedAt()).isEqualTo(now.minusSeconds(60));
    }

    @Test
    @DisplayName("onCreate should set UTC Instant createdAt and defaults for status, priority and retryCount if null")
    void onCreate_ShouldSetCreatedAtAndDefaults() {
        OutboxEvent event = new OutboxEvent();
        event.setStatus(null);
        event.setPriority(null);
        event.setRetryCount(null);

        event.onCreate();

        assertThat(event.getCreatedAt()).isNotNull().isInstanceOf(Instant.class);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(event.getPriority()).isZero();
        assertThat(event.getRetryCount()).isZero();
    }

    @Test
    @DisplayName("OutboxStatus enum values should include PENDING, SENT, FAILED")
    void outboxStatus_ShouldContainAllRequiredValues() {
        assertThat(OutboxStatus.values())
                .containsExactlyInAnyOrder(OutboxStatus.PENDING, OutboxStatus.SENT, OutboxStatus.FAILED);
    }
}
