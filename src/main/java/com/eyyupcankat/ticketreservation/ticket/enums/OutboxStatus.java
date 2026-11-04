package com.eyyupcankat.ticketreservation.ticket.enums;

/**
 * Status of transactional outbox events waiting to be published or published to Kafka.
 */
public enum OutboxStatus {
    PENDING,
    SENT,
    FAILED
}
