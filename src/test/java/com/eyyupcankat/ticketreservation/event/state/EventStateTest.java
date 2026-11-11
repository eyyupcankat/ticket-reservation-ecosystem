package com.eyyupcankat.ticketreservation.event.state;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Event State Pattern & Transition Matrix Unit Tests")
class EventStateTest {

    private Event event;

    @BeforeEach
    void setUp() {
        event = Event.builder()
                .userId(UUID.randomUUID())
                .name("Rock Festival")
                .date(LocalDateTime.now().plusDays(20))
                .endDate(LocalDateTime.now().plusDays(20).plusHours(3))
                .status(EventStatus.DRAFT)
                .build();
        event.setId(UUID.randomUUID());
        event.initEventState();
    }

    @Nested
    @DisplayName("DraftEventState Tests")
    class DraftEventStateTests {

        @Test
        @DisplayName("GIVEN Draft event WHEN publish called THEN status should be PUBLISHED")
        void shouldTransitionToPublishedWhenPublishCalled() {
            event.publish();
            assertThat(event.getStatus()).isEqualTo(EventStatus.PUBLISHED);
            assertThat(event.getState()).isInstanceOf(PublishedEventState.class);
        }

        @Test
        @DisplayName("GIVEN Draft event WHEN cancel called THEN status should be CANCELLED")
        void shouldTransitionToCancelledWhenCancelCalled() {
            event.cancel("Organizer requested cancellation");
            assertThat(event.getStatus()).isEqualTo(EventStatus.CANCELLED);
            assertThat(event.getState()).isInstanceOf(CancelledEventState.class);
        }

        @Test
        @DisplayName("GIVEN Draft event WHEN suspend called THEN throw BaseException")
        void shouldThrowExceptionWhenSuspendCalledOnDraft() {
            assertThatThrownBy(() -> event.suspend("Suspicious content"))
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_EVENT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Draft event WHEN resume called THEN throw BaseException")
        void shouldThrowExceptionWhenResumeCalledOnDraft() {
            assertThatThrownBy(() -> event.resume())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_EVENT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Draft event WHEN complete called THEN throw BaseException")
        void shouldThrowExceptionWhenCompleteCalledOnDraft() {
            assertThatThrownBy(() -> event.complete())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_EVENT_STATE_TRANSITION);
        }
    }

    @Nested
    @DisplayName("PublishedEventState Tests")
    class PublishedEventStateTests {

        @BeforeEach
        void setEventToPublished() {
            event.publish();
        }

        @Test
        @DisplayName("GIVEN Published event WHEN suspend called THEN status should be SUSPENDED")
        void shouldTransitionToSuspendedWhenSuspendCalled() {
            event.suspend("Under fraud investigation");
            assertThat(event.getStatus()).isEqualTo(EventStatus.SUSPENDED);
            assertThat(event.getState()).isInstanceOf(SuspendedEventState.class);
        }

        @Test
        @DisplayName("GIVEN Published event WHEN cancel called THEN status should be CANCELLED")
        void shouldTransitionToCancelledWhenCancelCalled() {
            event.cancel("Weather conditions");
            assertThat(event.getStatus()).isEqualTo(EventStatus.CANCELLED);
            assertThat(event.getState()).isInstanceOf(CancelledEventState.class);
        }

        @Test
        @DisplayName("GIVEN Published event WHEN complete called THEN status should be COMPLETED")
        void shouldTransitionToCompletedWhenCompleteCalled() {
            event.complete();
            assertThat(event.getStatus()).isEqualTo(EventStatus.COMPLETED);
            assertThat(event.getState()).isInstanceOf(CompletedEventState.class);
        }

        @Test
        @DisplayName("GIVEN Published event WHEN publish called again THEN throw BaseException")
        void shouldThrowExceptionWhenPublishCalledOnPublished() {
            assertThatThrownBy(() -> event.publish())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_EVENT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Published event WHEN resume called THEN throw BaseException")
        void shouldThrowExceptionWhenResumeCalledOnPublished() {
            assertThatThrownBy(() -> event.resume())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_EVENT_STATE_TRANSITION);
        }
    }

    @Nested
    @DisplayName("SuspendedEventState Tests")
    class SuspendedEventStateTests {

        @BeforeEach
        void setEventToSuspended() {
            event.publish();
            event.suspend("Fraud alert");
        }

        @Test
        @DisplayName("GIVEN Suspended event WHEN resume called THEN status should be PUBLISHED")
        void shouldTransitionToPublishedWhenResumeCalled() {
            event.resume();
            assertThat(event.getStatus()).isEqualTo(EventStatus.PUBLISHED);
            assertThat(event.getState()).isInstanceOf(PublishedEventState.class);
        }

        @Test
        @DisplayName("GIVEN Suspended event WHEN cancel called THEN status should be CANCELLED")
        void shouldTransitionToCancelledWhenCancelCalled() {
            event.cancel("Fraud confirmed");
            assertThat(event.getStatus()).isEqualTo(EventStatus.CANCELLED);
            assertThat(event.getState()).isInstanceOf(CancelledEventState.class);
        }

        @Test
        @DisplayName("GIVEN Suspended event WHEN publish called THEN throw BaseException")
        void shouldThrowExceptionWhenPublishCalledOnSuspended() {
            assertThatThrownBy(() -> event.publish())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_EVENT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Suspended event WHEN suspend called again THEN throw BaseException")
        void shouldThrowExceptionWhenSuspendCalledAgainOnSuspended() {
            assertThatThrownBy(() -> event.suspend("Another report"))
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_EVENT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Suspended event WHEN complete called THEN throw BaseException")
        void shouldThrowExceptionWhenCompleteCalledOnSuspended() {
            assertThatThrownBy(() -> event.complete())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_EVENT_STATE_TRANSITION);
        }
    }

    @Nested
    @DisplayName("CancelledEventState Tests")
    class CancelledEventStateTests {

        @BeforeEach
        void setEventToCancelled() {
            event.cancel("Event cancelled");
        }

        @Test
        @DisplayName("GIVEN Cancelled event WHEN publish called THEN throw BaseException")
        void shouldThrowExceptionWhenPublishCalledOnCancelled() {
            assertThatThrownBy(() -> event.publish())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_EVENT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Cancelled event WHEN resume called THEN throw BaseException")
        void shouldThrowExceptionWhenResumeCalledOnCancelled() {
            assertThatThrownBy(() -> event.resume())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_EVENT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Cancelled event WHEN complete called THEN throw BaseException")
        void shouldThrowExceptionWhenCompleteCalledOnCancelled() {
            assertThatThrownBy(() -> event.complete())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_EVENT_STATE_TRANSITION);
        }
    }

    @Nested
    @DisplayName("CompletedEventState Tests")
    class CompletedEventStateTests {

        @BeforeEach
        void setEventToCompleted() {
            event.publish();
            event.complete();
        }

        @Test
        @DisplayName("GIVEN Completed event WHEN publish called THEN throw BaseException")
        void shouldThrowExceptionWhenPublishCalledOnCompleted() {
            assertThatThrownBy(() -> event.publish())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_EVENT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Completed event WHEN suspend called THEN throw BaseException")
        void shouldThrowExceptionWhenSuspendCalledOnCompleted() {
            assertThatThrownBy(() -> event.suspend("Complaint after completion"))
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_EVENT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Completed event WHEN cancel called THEN throw BaseException")
        void shouldThrowExceptionWhenCancelCalledOnCompleted() {
            assertThatThrownBy(() -> event.cancel("Belated cancellation"))
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_EVENT_STATE_TRANSITION);
        }
    }

    @Nested
    @DisplayName("EventStateFactory Tests")
    class EventStateFactoryTests {

        @Test
        @DisplayName("GIVEN valid statuses WHEN EventStateFactory.from called THEN return correct state instances")
        void shouldReturnCorrectStateInstances() {
            assertThat(EventStateFactory.from(EventStatus.DRAFT)).isInstanceOf(DraftEventState.class);
            assertThat(EventStateFactory.from(EventStatus.PUBLISHED)).isInstanceOf(PublishedEventState.class);
            assertThat(EventStateFactory.from(EventStatus.SUSPENDED)).isInstanceOf(SuspendedEventState.class);
            assertThat(EventStateFactory.from(EventStatus.CANCELLED)).isInstanceOf(CancelledEventState.class);
            assertThat(EventStateFactory.from(EventStatus.COMPLETED)).isInstanceOf(CompletedEventState.class);
        }

        @Test
        @DisplayName("GIVEN null status WHEN EventStateFactory.from called THEN throw BaseException")
        void shouldThrowExceptionWhenStatusIsNull() {
            assertThatThrownBy(() -> EventStateFactory.from(null))
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.DATA_INTEGRITY_VIOLATION);
        }
    }
}

