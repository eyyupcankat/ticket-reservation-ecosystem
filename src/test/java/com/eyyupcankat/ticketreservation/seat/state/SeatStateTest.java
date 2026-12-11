package com.eyyupcankat.ticketreservation.seat.state;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Seat State Pattern & Transition Matrix Unit Tests")
class SeatStateTest {

    private Seat seat;

    @BeforeEach
    void setUp() {
        seat = Seat.builder()
                .eventId(UUID.randomUUID())
                .seatCode("A-101")
                .price(BigDecimal.valueOf(250.00))
                .status(SeatStatus.AVAILABLE)
                .build();
        seat.setId(UUID.randomUUID());
        seat.initSeatState();
    }

    @Nested
    @DisplayName("AvailableSeatState Tests")
    class AvailableSeatStateTests {

        @Test
        @DisplayName("GIVEN Available seat WHEN lock called THEN status should be LOCKED")
        void shouldTransitionToLockedWhenLockCalled() {
            seat.lock();
            assertThat(seat.getStatus()).isEqualTo(SeatStatus.LOCKED);
            assertThat(seat.getState()).isInstanceOf(LockedSeatState.class);
        }

        @Test
        @DisplayName("GIVEN Available seat WHEN block called THEN status should be BLOCKED")
        void shouldTransitionToBlockedWhenBlockCalled() {
            seat.block();
            assertThat(seat.getStatus()).isEqualTo(SeatStatus.BLOCKED);
            assertThat(seat.getState()).isInstanceOf(BlockedSeatState.class);
        }

        @Test
        @DisplayName("GIVEN Available seat WHEN releaseLock called THEN throw BaseException")
        void shouldThrowExceptionWhenReleaseLockCalledOnAvailable() {
            assertThatThrownBy(() -> seat.releaseLock())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Available seat WHEN sell called directly THEN throw BaseException")
        void shouldThrowExceptionWhenSellCalledDirectlyOnAvailable() {
            assertThatThrownBy(() -> seat.sell())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Available seat WHEN unblock called THEN throw BaseException")
        void shouldThrowExceptionWhenUnblockCalledOnAvailable() {
            assertThatThrownBy(() -> seat.unblock())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Available seat WHEN releaseForRefund called THEN throw BaseException (Fail-Secure)")
        void shouldThrowExceptionWhenReleaseForRefundCalledOnAvailable() {
            assertThatThrownBy(() -> seat.releaseForRefund())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }
    }

    @Nested
    @DisplayName("LockedSeatState Tests")
    class LockedSeatStateTests {

        @BeforeEach
        void setSeatToLocked() {
            seat.lock();
        }

        @Test
        @DisplayName("GIVEN Locked seat WHEN releaseLock called THEN status should be AVAILABLE")
        void shouldTransitionToAvailableWhenReleaseLockCalled() {
            seat.releaseLock();
            assertThat(seat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
            assertThat(seat.getState()).isInstanceOf(AvailableSeatState.class);
        }

        @Test
        @DisplayName("GIVEN Locked seat WHEN sell called THEN status should be SOLD")
        void shouldTransitionToSoldWhenSellCalled() {
            seat.sell();
            assertThat(seat.getStatus()).isEqualTo(SeatStatus.SOLD);
            assertThat(seat.getState()).isInstanceOf(SoldSeatState.class);
        }

        @Test
        @DisplayName("GIVEN Locked seat WHEN lock called again THEN throw BaseException")
        void shouldThrowExceptionWhenLockCalledOnLocked() {
            assertThatThrownBy(() -> seat.lock())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Locked seat WHEN block called THEN throw BaseException")
        void shouldThrowExceptionWhenBlockCalledOnLocked() {
            assertThatThrownBy(() -> seat.block())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Locked seat WHEN unblock called THEN throw BaseException")
        void shouldThrowExceptionWhenUnblockCalledOnLocked() {
            assertThatThrownBy(() -> seat.unblock())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Locked seat WHEN releaseForRefund called THEN throw BaseException (Fail-Secure)")
        void shouldThrowExceptionWhenReleaseForRefundCalledOnLocked() {
            assertThatThrownBy(() -> seat.releaseForRefund())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }
    }

    @Nested
    @DisplayName("SoldSeatState Tests")
    class SoldSeatStateTests {

        @BeforeEach
        void setSeatToSold() {
            seat.lock();
            seat.sell();
        }

        @Test
        @DisplayName("GIVEN Sold seat WHEN releaseForRefund called THEN status should transition to AVAILABLE and clear lock metadata")
        void shouldTransitionToAvailableWhenReleaseForRefundCalledOnSold() {
            seat.setLockedBy(UUID.randomUUID());
            seat.setLockExpiresAt(java.time.Instant.now().plusSeconds(300));

            seat.releaseForRefund();

            assertThat(seat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
            assertThat(seat.getState()).isInstanceOf(AvailableSeatState.class);
            assertThat(seat.getLockedBy()).isNull();
            assertThat(seat.getLockExpiresAt()).isNull();
        }

        @Test
        @DisplayName("GIVEN Sold seat WHEN lock called THEN throw BaseException")
        void shouldThrowExceptionWhenLockCalledOnSold() {
            assertThatThrownBy(() -> seat.lock())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Sold seat WHEN releaseLock called THEN throw BaseException")
        void shouldThrowExceptionWhenReleaseLockCalledOnSold() {
            assertThatThrownBy(() -> seat.releaseLock())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Sold seat WHEN sell called again THEN throw BaseException")
        void shouldThrowExceptionWhenSellCalledOnSold() {
            assertThatThrownBy(() -> seat.sell())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Sold seat WHEN block called THEN throw BaseException")
        void shouldThrowExceptionWhenBlockCalledOnSold() {
            assertThatThrownBy(() -> seat.block())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Sold seat WHEN unblock called THEN throw BaseException")
        void shouldThrowExceptionWhenUnblockCalledOnSold() {
            assertThatThrownBy(() -> seat.unblock())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }
    }

    @Nested
    @DisplayName("BlockedSeatState Tests")
    class BlockedSeatStateTests {

        @BeforeEach
        void setSeatToBlocked() {
            seat.block();
        }

        @Test
        @DisplayName("GIVEN Blocked seat WHEN unblock called THEN status should be AVAILABLE")
        void shouldTransitionToAvailableWhenUnblockCalled() {
            seat.unblock();
            assertThat(seat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
            assertThat(seat.getState()).isInstanceOf(AvailableSeatState.class);
        }

        @Test
        @DisplayName("GIVEN Blocked seat WHEN lock called THEN throw BaseException")
        void shouldThrowExceptionWhenLockCalledOnBlocked() {
            assertThatThrownBy(() -> seat.lock())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Blocked seat WHEN releaseLock called THEN throw BaseException")
        void shouldThrowExceptionWhenReleaseLockCalledOnBlocked() {
            assertThatThrownBy(() -> seat.releaseLock())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Blocked seat WHEN sell called THEN throw BaseException")
        void shouldThrowExceptionWhenSellCalledOnBlocked() {
            assertThatThrownBy(() -> seat.sell())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Blocked seat WHEN block called again THEN throw BaseException")
        void shouldThrowExceptionWhenBlockCalledAgainOnBlocked() {
            assertThatThrownBy(() -> seat.block())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }

        @Test
        @DisplayName("GIVEN Blocked seat WHEN releaseForRefund called THEN throw BaseException (Fail-Secure)")
        void shouldThrowExceptionWhenReleaseForRefundCalledOnBlocked() {
            assertThatThrownBy(() -> seat.releaseForRefund())
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION);
        }
    }

    @Nested
    @DisplayName("SeatStateFactory Tests")
    class SeatStateFactoryTests {

        @Test
        @DisplayName("GIVEN valid statuses WHEN SeatStateFactory.from called THEN return correct state instances")
        void shouldReturnCorrectStateInstances() {
            assertThat(SeatStateFactory.from(SeatStatus.AVAILABLE)).isInstanceOf(AvailableSeatState.class);
            assertThat(SeatStateFactory.from(SeatStatus.LOCKED)).isInstanceOf(LockedSeatState.class);
            assertThat(SeatStateFactory.from(SeatStatus.SOLD)).isInstanceOf(SoldSeatState.class);
            assertThat(SeatStateFactory.from(SeatStatus.BLOCKED)).isInstanceOf(BlockedSeatState.class);
        }

        @Test
        @DisplayName("GIVEN null status WHEN SeatStateFactory.from called THEN throw BaseException")
        void shouldThrowExceptionWhenStatusIsNull() {
            assertThatThrownBy(() -> SeatStateFactory.from(null))
                    .isInstanceOf(BaseException.class)
                    .extracting("messageType")
                    .isEqualTo(MessageType.DATA_INTEGRITY_VIOLATION);
        }
    }
}

