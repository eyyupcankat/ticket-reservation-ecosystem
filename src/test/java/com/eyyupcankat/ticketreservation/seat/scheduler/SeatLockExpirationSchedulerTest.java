package com.eyyupcankat.ticketreservation.seat.scheduler;

import com.eyyupcankat.ticketreservation.seat.service.SeatLockService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("SeatLockExpirationScheduler Unit Tests")
class SeatLockExpirationSchedulerTest {

    @Mock
    private SeatLockService seatLockService;

    @InjectMocks
    private SeatLockExpirationScheduler scheduler;

    @Test
    @DisplayName("cleanupExpiredSeatLocks should trigger seatLockService.releaseExpiredLocks()")
    void cleanupExpiredSeatLocks_ShouldInvokeService() {
        given(seatLockService.releaseExpiredLocks()).willReturn(3);

        scheduler.cleanupExpiredSeatLocks();

        verify(seatLockService).releaseExpiredLocks();
    }
}
