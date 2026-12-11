package com.eyyupcankat.ticketreservation.common.exception;

import org.springframework.http.HttpStatus;

public enum MessageType {

    // 1xxx – General & Infrastructure
    GENERAL_EXCEPTION("1000", "An unexpected error occurred. Please try again later.",
            HttpStatus.INTERNAL_SERVER_ERROR),
    HOSTNAME_NOT_RESOLVED("1001", "Service host '%s' could not be resolved. Please check network configuration.",
            HttpStatus.INTERNAL_SERVER_ERROR),
    DATA_INTEGRITY_VIOLATION("1002", "A data integrity constraint was violated: %s", HttpStatus.CONFLICT),
    ACCESS_DENIED("1005", "You do not have permission to access this resource.", HttpStatus.FORBIDDEN),
    UNAUTHORIZED("1006", "Full authentication is required to access this resource.", HttpStatus.UNAUTHORIZED),
    TOKEN_EXPIRED("1007", "JWT token has expired. Please re-authenticate.", HttpStatus.UNAUTHORIZED),
    INVALID_TOKEN("1008", "Invalid or malformed JWT token: %s", HttpStatus.UNAUTHORIZED),
    AUTHENTICATION_ROLE_NOT_FOUND("1009", "User identity does not contain an assigned valid role.",
            HttpStatus.FORBIDDEN),
    INVALID_REFRESH_TOKEN("1010", "Invalid, expired, or malformed refresh token: %s", HttpStatus.UNAUTHORIZED),
    ACCOUNT_SUSPENDED("1011", "Account has been suspended. Please contact customer support.", HttpStatus.FORBIDDEN),
    TOO_MANY_REQUESTS("1012", "Too many requests. Please try again in %d seconds.", HttpStatus.TOO_MANY_REQUESTS),
    DISTRIBUTED_LOCK_ACQUISITION_FAILED("1013",
            "Could not acquire distributed lock for resource '%s' within %d ms. Please try again.",
            HttpStatus.CONFLICT),
    DISTRIBUTED_LOCK_INTERRUPTED("1014",
            "Thread was interrupted while waiting for distributed lock on resource '%s'.",
            HttpStatus.INTERNAL_SERVER_ERROR),
    DISTRIBUTED_LOCK_RELEASE_FAILED("1015",
            "Failed to release distributed lock for resource '%s' because it is not held by the current thread or has expired.",
            HttpStatus.CONFLICT),
    INVALID_LOCK_PARAMETER("1016",
            "Invalid distributed lock parameter: %s",
            HttpStatus.BAD_REQUEST),
    IDEMPOTENCY_KEY_REQUIRED("1017",
            "Idempotency-Key header is required for this operation.",
            HttpStatus.BAD_REQUEST),
    IDEMPOTENT_REQUEST_IN_PROGRESS("1018",
            "A request with the same Idempotency-Key is currently being processed. Please wait.",
            HttpStatus.CONFLICT),
    IDEMPOTENCY_PAYLOAD_MISMATCH("1019",
            "Idempotency-Key has already been used with a different request payload.",
            HttpStatus.BAD_REQUEST),
    TOKEN_REVOKED("1020", "JWT token has been revoked. Please re-authenticate.", HttpStatus.UNAUTHORIZED),
    SERVICE_UNAVAILABLE("1021", "Service is temporarily unavailable. Please try again later.",
            HttpStatus.SERVICE_UNAVAILABLE),

    // 2xxx – User
    USER_NOT_FOUND("2000", "User with %s '%s' was not found.", HttpStatus.NOT_FOUND),
    USER_ALREADY_EXISTS("2001", "A user with %s '%s' already exists.", HttpStatus.CONFLICT),
    ORGANIZER_NOT_VERIFIED("2004", "Organizer account is not verified by admin yet.", HttpStatus.FORBIDDEN),
    INVALID_CREDENTIALS("2005", "Invalid email or password.", HttpStatus.UNAUTHORIZED),

    // 3xxx – Event
    EVENT_NOT_FOUND("3000", "Event with %s '%s' was not found.", HttpStatus.NOT_FOUND),
    EVENT_DATE_IN_PAST("3001", "Event date '%s' is invalid because it is in the past.", HttpStatus.BAD_REQUEST),
    EVENT_ALREADY_CANCELLED("3002", "Event with id '%s' is cancelled and cannot be modified or booked.",
            HttpStatus.BAD_REQUEST),
    INVALID_EVENT_STATE_TRANSITION("3003", "Invalid event state transition from '%s' to '%s'.", HttpStatus.BAD_REQUEST),
    EVENT_NOT_AVAILABLE_FOR_PURCHASE("3004", "Event with id '%s' is not available for purchase (current status: %s).",
            HttpStatus.CONFLICT),

    // 4xxx – Seat & Reservation
    SEAT_NOT_FOUND("4000", "Seat with %s '%s' was not found.", HttpStatus.NOT_FOUND),
    SEAT_ALREADY_RESERVED("4001", "Seat '%s' is already reserved or occupied.", HttpStatus.CONFLICT),
    SEAT_NOT_ELIGIBLE_FOR_LOCK("4002", "Seat '%s' is not eligible to be locked. Current status: %s.",
            HttpStatus.BAD_REQUEST),
    SEAT_LOCK_EXPIRED("4003", "The lock on seat '%s' has expired. Please try again.", HttpStatus.CONFLICT),
    CONCURRENCY_OPTIMISTIC_LOCK("4004",
            "A concurrent modification conflict occurred for seat '%s'. Please retry your request.",
            HttpStatus.CONFLICT),
    INVALID_SEAT_GENERATION_REQUEST("4005", "Invalid seat generation request: %s", HttpStatus.BAD_REQUEST),
    SEATS_ALREADY_GENERATED("4006", "Seats have already been generated for event id '%s'.", HttpStatus.CONFLICT),
    VENUE_CAPACITY_EXCEEDED("4007", "Requested seats count (%d) exceeds venue capacity (%d) for venue '%s'.",
            HttpStatus.BAD_REQUEST),
    INVALID_SEAT_STATE_TRANSITION("4008", "Invalid seat state transition from '%s' to '%s'.", HttpStatus.BAD_REQUEST),
    SEAT_ALREADY_LOCKED_BY_OTHER("4009", "Seat '%s' is currently reserved by another user.", HttpStatus.CONFLICT),
    SEAT_UNLOCK_FORBIDDEN("4010",
            "You are not authorized to unlock seat '%s'. Only the reserving user or an admin can unlock it.",
            HttpStatus.FORBIDDEN),
    SEAT_NOT_LOCKED_FOR_PURCHASE("4011",
            "Seat '%s' must be locked before purchase. Current status: %s.",
            HttpStatus.BAD_REQUEST),

    // 5xxx – Ticket & Payment
    TICKET_NOT_FOUND("5000", "Ticket with %s '%s' was not found.", HttpStatus.NOT_FOUND),
    PAYMENT_FAILED("5001", "Payment processing failed for ticket '%s'. Reason: %s.", HttpStatus.BAD_REQUEST),
    PAYMENT_GATEWAY_UNAVAILABLE("5002", "Payment gateway is temporarily unavailable. Please try again later.",
            HttpStatus.SERVICE_UNAVAILABLE),
    PAYMENT_REJECTED("5003", "Payment was rejected by the payment gateway: %s", HttpStatus.BAD_REQUEST),
    REFUND_GATEWAY_UNAVAILABLE("5004", "Refund service is temporarily unavailable. Please try again later.",
            HttpStatus.SERVICE_UNAVAILABLE),
    INVALID_PAYMENT_REQUEST("5005", "Invalid payment request: %s", HttpStatus.BAD_REQUEST),
    SUB_MERCHANT_ALREADY_REGISTERED("5006", "Organizer already has a registered sub-merchant account.",
            HttpStatus.CONFLICT),
    SUB_MERCHANT_VERIFICATION_FAILED("5007", "Sub-merchant KYC verification failed: %s", HttpStatus.BAD_REQUEST),
    ORGANIZER_KYC_REQUIRED("5008",
            "Organizer must complete sub-merchant KYC onboarding before ticket sales.", HttpStatus.CONFLICT),
    SUB_MERCHANT_GATEWAY_UNAVAILABLE("5009",
            "Sub-merchant verification service is temporarily unavailable. Please try again later.",
            HttpStatus.SERVICE_UNAVAILABLE),
    TICKET_PURCHASE_IN_PROGRESS("5010",
            "A ticket purchase for seat '%s' is already in progress.",
            HttpStatus.CONFLICT),
    TICKET_NOT_ELIGIBLE_FOR_REFUND("5011",
            "Ticket '%s' is not eligible for refund. Current status: %s.",
            HttpStatus.CONFLICT),
    TICKET_PAYOUT_ALREADY_APPROVED("5012",
            "Ticket '%s' cannot be refunded because organizer payout is not HELD (current payout status: %s).",
            HttpStatus.CONFLICT),
    EVENT_NOT_ELIGIBLE_FOR_REFUND("5013",
            "Ticket refund is not allowed for event '%s': %s.",
            HttpStatus.CONFLICT),

    // 6xxx - Venue & SeatMap
    VENUE_NOT_FOUND("6000", "Venue with %s '%s' was not found.", HttpStatus.NOT_FOUND),
    VENUE_SEAT_MAP_NOT_FOUND("6001", "Seat map for venue id '%s' was not found.", HttpStatus.NOT_FOUND),
    VENUE_ALREADY_BOOKED("6002", "Venue with id '%s' is already booked between '%s' and '%s'.", HttpStatus.CONFLICT),

    // 7xxx - Pricing
    PRICING_STRATEGY_NOT_FOUND("7000", "Pricing strategy '%s' was not found.", HttpStatus.NOT_FOUND),
    INVALID_PRICING_CONTEXT("7001", "Pricing context is invalid: %s", HttpStatus.BAD_REQUEST),

    // 8xxx - Event Reporting & Fraud Prevention
    EVENT_ALREADY_REPORTED("8000", "You have already reported event with id '%s'.", HttpStatus.CONFLICT),
    REPORT_NOT_FOUND("8001", "Report with id '%s' was not found.", HttpStatus.NOT_FOUND),

    // 9xxx - Outbox & Messaging
    UNKNOWN_OUTBOX_EVENT_TYPE("9000", "Unknown or unsupported outbox event type: '%s'.",
            HttpStatus.INTERNAL_SERVER_ERROR),
    KAFKA_PUBLISH_FAILED("9001", "Failed to publish outbox event '%s' to Kafka topic '%s': %s",
            HttpStatus.SERVICE_UNAVAILABLE),
    INVALID_KAFKA_MESSAGE("9002", "Invalid or malformed Kafka message: %s", HttpStatus.BAD_REQUEST),
    KAFKA_IDEMPOTENCY_UNAVAILABLE("9003", "Kafka consumer idempotency store is unavailable: %s",
            HttpStatus.SERVICE_UNAVAILABLE);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    MessageType(String code, String message, HttpStatus httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }

    public String getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }
}
