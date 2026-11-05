package com.eyyupcankat.ticketreservation.ticket.repository;

import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class OutboxEventRepositoryTest {

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Test
    @DisplayName("Should poll pending outbox events ordered by createdAt ascending using composite index")
    void shouldPollPendingEventsOrderedByCreatedAtAsc() {
        // Arrange
        UUID ticketId1 = UUID.randomUUID();
        UUID ticketId2 = UUID.randomUUID();

        OutboxEvent olderEvent = OutboxEvent.builder()
                .aggregateType("Ticket")
                .aggregateId(ticketId1)
                .eventType("TicketPurchasedEvent")
                .payloadJson("{\"ticketId\":\"" + ticketId1 + "\"}")
                .status(OutboxStatus.PENDING)
                .createdAt(LocalDateTime.now().minusMinutes(5))
                .build();

        OutboxEvent newerEvent = OutboxEvent.builder()
                .aggregateType("Ticket")
                .aggregateId(ticketId2)
                .eventType("TicketPurchasedEvent")
                .payloadJson("{\"ticketId\":\"" + ticketId2 + "\"}")
                .status(OutboxStatus.PENDING)
                .createdAt(LocalDateTime.now().minusMinutes(1))
                .build();

        OutboxEvent sentEvent = OutboxEvent.builder()
                .aggregateType("Ticket")
                .aggregateId(UUID.randomUUID())
                .eventType("TicketPurchasedEvent")
                .payloadJson("{}")
                .status(OutboxStatus.SENT)
                .createdAt(LocalDateTime.now().minusMinutes(10))
                .build();

        entityManager.persist(olderEvent);
        entityManager.persist(newerEvent);
        entityManager.persist(sentEvent);
        entityManager.flush();
        entityManager.clear();

        // Act - Poll top 10 pending events
        List<OutboxEvent> pendingEvents = outboxEventRepository.findByStatusOrderByCreatedAtAsc(
                OutboxStatus.PENDING,
                PageRequest.of(0, 10)
        );

        // Assert - Only PENDING events returned, ordered chronologically
        assertThat(pendingEvents).hasSize(2);
        assertThat(pendingEvents.get(0).getAggregateId()).isEqualTo(ticketId1);
        assertThat(pendingEvents.get(1).getAggregateId()).isEqualTo(ticketId2);
    }

    @Test
    @DisplayName("Should find outbox events by aggregateType and aggregateId")
    void shouldFindByAggregateTypeAndAggregateId() {
        // Arrange
        UUID targetAggregateId = UUID.randomUUID();

        OutboxEvent event1 = OutboxEvent.builder()
                .aggregateType("Ticket")
                .aggregateId(targetAggregateId)
                .eventType("TicketPurchasedEvent")
                .payloadJson("{\"action\":\"purchase\"}")
                .status(OutboxStatus.SENT)
                .build();

        OutboxEvent event2 = OutboxEvent.builder()
                .aggregateType("Ticket")
                .aggregateId(targetAggregateId)
                .eventType("TicketRefundedEvent")
                .payloadJson("{\"action\":\"refund\"}")
                .status(OutboxStatus.PENDING)
                .build();

        entityManager.persist(event1);
        entityManager.persist(event2);
        entityManager.flush();
        entityManager.clear();

        // Act
        List<OutboxEvent> events = outboxEventRepository.findByAggregateTypeAndAggregateId("Ticket", targetAggregateId);

        // Assert
        assertThat(events).hasSize(2);
        assertThat(events).extracting(OutboxEvent::getEventType)
                .containsExactlyInAnyOrder("TicketPurchasedEvent", "TicketRefundedEvent");
    }

    @Test
    @DisplayName("Should count events by status for health monitoring and metrics")
    void shouldCountByStatus() {
        // Arrange
        OutboxEvent pending = OutboxEvent.builder().aggregateType("Ticket").aggregateId(UUID.randomUUID()).eventType("A").payloadJson("{}").status(OutboxStatus.PENDING).build();
        OutboxEvent failed = OutboxEvent.builder().aggregateType("Ticket").aggregateId(UUID.randomUUID()).eventType("B").payloadJson("{}").status(OutboxStatus.FAILED).build();

        entityManager.persist(pending);
        entityManager.persist(failed);
        entityManager.flush();
        entityManager.clear();

        // Act & Assert
        assertThat(outboxEventRepository.countByStatus(OutboxStatus.PENDING)).isGreaterThanOrEqualTo(1);
        assertThat(outboxEventRepository.countByStatus(OutboxStatus.FAILED)).isGreaterThanOrEqualTo(1);
    }
}
