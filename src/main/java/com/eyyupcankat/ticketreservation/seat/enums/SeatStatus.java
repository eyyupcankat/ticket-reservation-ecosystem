package com.eyyupcankat.ticketreservation.seat.enums;

/**
 * Seat availability status for concurrency control.
 */
public enum SeatStatus {
    AVAILABLE,
    LOCKED,
    SOLD,
    BLOCKED
}
