package com.eyyupcankat.ticketreservation.ticket.repository;

import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link OutboxEventRepository} için PostgreSQL üzerinde çalışan {@code @DataJpaTest} slice testleri.
 *
 * <p>V3 ve V11 Flyway göçleriyle oluşan {@code outbox_events} tablosu üzerinde:
 * <ul>
 *   <li>{@link OutboxEventType} JPA converter dönüşümünü,</li>
 *   <li>{@link Instant} UTC zaman damgası sıralamasını,</li>
 *   <li>{@code findReadyPendingEvents} sorgusunun {@code priority DESC, createdAt ASC} önceliklendirme
 *       ve {@code nextRetryAt} exponential backoff filtrelemesini doğrular.</li>
 * </ul>
 */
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
        Instant now = Instant.now();

        OutboxEvent olderEvent = OutboxEvent.builder()
                .aggregateType("TICKET")
                .aggregateId(ticketId1)
                .eventType(OutboxEventType.TICKET_PURCHASED)
                .payloadJson("{\"ticketId\":\"" + ticketId1 + "\"}")
                .status(OutboxStatus.PENDING)
                .createdAt(now.minusSeconds(300))
                .build();

        OutboxEvent newerEvent = OutboxEvent.builder()
                .aggregateType("TICKET")
                .aggregateId(ticketId2)
                .eventType(OutboxEventType.TICKET_PURCHASED)
                .payloadJson("{\"ticketId\":\"" + ticketId2 + "\"}")
                .status(OutboxStatus.PENDING)
                .createdAt(now.minusSeconds(60))
                .build();

        OutboxEvent sentEvent = OutboxEvent.builder()
                .aggregateType("TICKET")
                .aggregateId(UUID.randomUUID())
                .eventType(OutboxEventType.TICKET_PURCHASED)
                .payloadJson("{}")
                .status(OutboxStatus.SENT)
                .createdAt(now.minusSeconds(600))
                .processedAt(now.minusSeconds(590))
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
    @DisplayName("Should order ready pending events by priority DESC then createdAt ASC to prevent Head-of-Line blocking")
    void shouldOrderReadyPendingEventsByPriorityDescThenCreatedAtAsc() {
        // Arrange
        Instant now = Instant.now();
        UUID lowPriorityOlderId = UUID.randomUUID();
        UUID lowPriorityNewerId = UUID.randomUUID();
        UUID highPriorityOtpId = UUID.randomUUID();

        OutboxEvent lowPriorityOlder = OutboxEvent.builder()
                .aggregateType("TICKET")
                .aggregateId(lowPriorityOlderId)
                .eventType(OutboxEventType.TICKET_PURCHASED)
                .payloadJson("{\"order\":\"low-older\"}")
                .status(OutboxStatus.PENDING)
                .priority(0)
                .createdAt(now.minusSeconds(300))
                .build();

        OutboxEvent lowPriorityNewer = OutboxEvent.builder()
                .aggregateType("TICKET")
                .aggregateId(lowPriorityNewerId)
                .eventType(OutboxEventType.TICKET_PURCHASED)
                .payloadJson("{\"order\":\"low-newer\"}")
                .status(OutboxStatus.PENDING)
                .priority(0)
                .createdAt(now.minusSeconds(120))
                .build();

        // Daha geç oluşturulmasına rağmen priority=10 olduğu için en başta dönmelidir.
        OutboxEvent highPriorityOtp = OutboxEvent.builder()
                .aggregateType("AUTH")
                .aggregateId(highPriorityOtpId)
                .eventType(OutboxEventType.AUTH_OTP_REQUESTED)
                .payloadJson("{\"otp\":\"123456\"}")
                .status(OutboxStatus.PENDING)
                .priority(10)
                .createdAt(now.minusSeconds(10))
                .build();

        entityManager.persist(lowPriorityOlder);
        entityManager.persist(lowPriorityNewer);
        entityManager.persist(highPriorityOtp);
        entityManager.flush();
        entityManager.clear();

        // Act
        List<OutboxEvent> readyEvents = outboxEventRepository.findReadyPendingEvents(
                OutboxStatus.PENDING,
                now,
                PageRequest.of(0, 10)
        );

        // Assert - priority DESC, createdAt ASC
        assertThat(readyEvents)
                .extracting(OutboxEvent::getAggregateId)
                .containsExactly(highPriorityOtpId, lowPriorityOlderId, lowPriorityNewerId);

        // Pageable batch limit doğrulaması
        List<OutboxEvent> limitedBatch = outboxEventRepository.findReadyPendingEvents(
                OutboxStatus.PENDING,
                now,
                PageRequest.of(0, 2)
        );
        assertThat(limitedBatch)
                .extracting(OutboxEvent::getAggregateId)
                .containsExactly(highPriorityOtpId, lowPriorityOlderId);
    }

    @Test
    @DisplayName("Should filter findReadyPendingEvents by nextRetryAt <= now or null and exclude future backoff or non-PENDING")
    void shouldFilterByNextRetryAtAndStatusInFindReadyPendingEvents() {
        // Arrange
        Instant now = Instant.now();
        UUID nullRetryId = UUID.randomUUID();
        UUID dueRetryId = UUID.randomUUID();
        UUID futureRetryId = UUID.randomUUID();

        OutboxEvent neverRetried = OutboxEvent.builder()
                .aggregateType("TICKET")
                .aggregateId(nullRetryId)
                .eventType(OutboxEventType.TICKET_PURCHASED)
                .payloadJson("{\"case\":\"null-retry\"}")
                .status(OutboxStatus.PENDING)
                .nextRetryAt(null)
                .createdAt(now.minusSeconds(200))
                .build();

        OutboxEvent dueForRetry = OutboxEvent.builder()
                .aggregateType("TICKET")
                .aggregateId(dueRetryId)
                .eventType(OutboxEventType.TICKET_REFUND_REQUESTED)
                .payloadJson("{\"case\":\"due-retry\"}")
                .status(OutboxStatus.PENDING)
                .retryCount(2)
                .nextRetryAt(now.minusSeconds(5))
                .lastError("Broker timeout")
                .createdAt(now.minusSeconds(100))
                .build();

        OutboxEvent inFutureBackoff = OutboxEvent.builder()
                .aggregateType("TICKET")
                .aggregateId(futureRetryId)
                .eventType(OutboxEventType.TICKET_REFUNDED)
                .payloadJson("{\"case\":\"future-backoff\"}")
                .status(OutboxStatus.PENDING)
                .retryCount(3)
                .nextRetryAt(now.plusSeconds(120))
                .lastError("Kafka unavailable")
                .createdAt(now.minusSeconds(50))
                .build();

        OutboxEvent failedEvent = OutboxEvent.builder()
                .aggregateType("PAYMENT")
                .aggregateId(UUID.randomUUID())
                .eventType(OutboxEventType.PAYMENT_COMPENSATION_FAILED)
                .payloadJson("{\"case\":\"failed\"}")
                .status(OutboxStatus.FAILED)
                .retryCount(5)
                .nextRetryAt(null)
                .lastError("Max retries exceeded")
                .createdAt(now.minusSeconds(300))
                .build();

        OutboxEvent sentEvent = OutboxEvent.builder()
                .aggregateType("TICKET")
                .aggregateId(UUID.randomUUID())
                .eventType(OutboxEventType.TICKET_PURCHASED)
                .payloadJson("{\"case\":\"sent\"}")
                .status(OutboxStatus.SENT)
                .processedAt(now.minusSeconds(10))
                .createdAt(now.minusSeconds(400))
                .build();

        entityManager.persist(neverRetried);
        entityManager.persist(dueForRetry);
        entityManager.persist(inFutureBackoff);
        entityManager.persist(failedEvent);
        entityManager.persist(sentEvent);
        entityManager.flush();
        entityManager.clear();

        // Act
        List<OutboxEvent> readyEvents = outboxEventRepository.findReadyPendingEvents(
                OutboxStatus.PENDING,
                now,
                PageRequest.of(0, 10)
        );

        // Assert - Sadece nextRetryAt null veya <= now olan PENDING kayıtlar dönmelidir
        assertThat(readyEvents)
                .extracting(OutboxEvent::getAggregateId)
                .containsExactly(nullRetryId, dueRetryId);
    }

    @Test
    @DisplayName("Should find outbox events by aggregateType and aggregateId with OutboxEventType converter round-trip")
    void shouldFindByAggregateTypeAndAggregateId() {
        // Arrange
        UUID targetAggregateId = UUID.randomUUID();

        OutboxEvent event1 = OutboxEvent.builder()
                .aggregateType("TICKET")
                .aggregateId(targetAggregateId)
                .eventType(OutboxEventType.TICKET_PURCHASED)
                .payloadJson("{\"action\":\"purchase\"}")
                .status(OutboxStatus.SENT)
                .build();

        OutboxEvent event2 = OutboxEvent.builder()
                .aggregateType("TICKET")
                .aggregateId(targetAggregateId)
                .eventType(OutboxEventType.TICKET_REFUNDED)
                .payloadJson("{\"action\":\"refund\"}")
                .status(OutboxStatus.PENDING)
                .build();

        entityManager.persist(event1);
        entityManager.persist(event2);
        entityManager.flush();
        entityManager.clear();

        // Act
        List<OutboxEvent> events = outboxEventRepository.findByAggregateTypeAndAggregateId("TICKET", targetAggregateId);

        // Assert
        assertThat(events).hasSize(2);
        assertThat(events).extracting(OutboxEvent::getEventType)
                .containsExactlyInAnyOrder(OutboxEventType.TICKET_PURCHASED, OutboxEventType.TICKET_REFUNDED);

        // DB'de enum sabit adı ("TICKET_PURCHASED") değil domain olay adı ("TicketPurchasedEvent") saklandığını doğrula
        Object rawEventType = entityManager.getEntityManager()
                .createNativeQuery("SELECT event_type FROM outbox_events WHERE id = :id")
                .setParameter("id", event1.getId())
                .getSingleResult();
        assertThat(rawEventType).isEqualTo("TicketPurchasedEvent");
    }

    @Test
    @DisplayName("Should count events by status for health monitoring and metrics")
    void shouldCountByStatus() {
        // Arrange
        OutboxEvent pending = OutboxEvent.builder()
                .aggregateType("TICKET")
                .aggregateId(UUID.randomUUID())
                .eventType(OutboxEventType.TICKET_PURCHASED)
                .payloadJson("{}")
                .status(OutboxStatus.PENDING)
                .build();

        OutboxEvent failed = OutboxEvent.builder()
                .aggregateType("EVENT")
                .aggregateId(UUID.randomUUID())
                .eventType(OutboxEventType.REFUND_SURGE_ALERT)
                .payloadJson("{}")
                .status(OutboxStatus.FAILED)
                .build();

        entityManager.persist(pending);
        entityManager.persist(failed);
        entityManager.flush();
        entityManager.clear();

        // Act & Assert
        assertThat(outboxEventRepository.countByStatus(OutboxStatus.PENDING)).isGreaterThanOrEqualTo(1);
        assertThat(outboxEventRepository.countByStatus(OutboxStatus.FAILED)).isGreaterThanOrEqualTo(1);
    }
}
