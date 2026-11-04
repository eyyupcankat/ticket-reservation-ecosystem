package com.eyyupcankat.ticketreservation.ticket.entity;

import com.eyyupcankat.ticketreservation.ticket.enums.OutboxStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("OutboxEvent Entity Unit Tests")
class OutboxEventTest {

    @Test
    @DisplayName("Builder and getters should work as expected")
    void outboxEvent_ShouldConstructCorrectly() {
        UUID eventId = UUID.randomUUID();
        UUID aggregateId = UUID.randomUUID();

        OutboxEvent event = OutboxEvent.builder()
                .id(eventId)
                .aggregateType("TICKET")
                .aggregateId(aggregateId)
                .eventType("TicketPurchasedEvent")
                .payloadJson("{\"ticketId\":\"" + aggregateId + "\"}")
                .status(OutboxStatus.PENDING)
                .build();

        assertThat(event.getId()).isEqualTo(eventId);
        assertThat(event.getAggregateType()).isEqualTo("TICKET");
        assertThat(event.getAggregateId()).isEqualTo(aggregateId);
        assertThat(event.getEventType()).isEqualTo("TicketPurchasedEvent");
        assertThat(event.getPayloadJson()).contains(aggregateId.toString());
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
    }

    @Test
    @DisplayName("onCreate should set createdAt and default status to PENDING if null")
    void onCreate_ShouldSetCreatedAtAndDefaultStatus() {
        OutboxEvent event = new OutboxEvent();
        event.onCreate();

        assertThat(event.getCreatedAt()).isNotNull();
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
    }

    @Test
    @DisplayName("OutboxStatus enum values should include PENDING, SENT, FAILED")
    void outboxStatus_ShouldContainAllRequiredValues() {
        assertThat(OutboxStatus.values())
                .containsExactlyInAnyOrder(OutboxStatus.PENDING, OutboxStatus.SENT, OutboxStatus.FAILED);
    }
}
