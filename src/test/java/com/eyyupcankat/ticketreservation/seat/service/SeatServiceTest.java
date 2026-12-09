package com.eyyupcankat.ticketreservation.seat.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatStatusChangeRequestDto;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.mapper.SeatMapper;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * SeatServiceImpl için JUnit 5 + Mockito Unit Testleri.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("SeatService Unit Tests")
class SeatServiceTest {

    @Mock
    private SeatRepository seatRepository;

    @Mock
    private SeatMapper seatMapper;

    @Mock
    private SeatLockService seatLockService;

    @InjectMocks
    private SeatServiceImpl seatService;

    private UUID seatId;
    private UUID eventId;
    private Seat seatEntity;
    private SeatResponseDto seatResponseDto;

    @BeforeEach
    void setUp() {
        seatId = UUID.randomUUID();
        eventId = UUID.randomUUID();

        seatEntity = Seat.builder()
                .eventId(eventId)
                .seatCode("A-01")
                .price(BigDecimal.valueOf(250.00))
                .status(SeatStatus.AVAILABLE)
                .version(0L)
                .build();
        seatEntity.setId(seatId);

        seatResponseDto = SeatResponseDto.builder()
                .id(seatId)
                .eventId(eventId)
                .seatCode("A-01")
                .price(BigDecimal.valueOf(250.00))
                .status(SeatStatus.AVAILABLE)
                .version(0L)
                .build();
    }

    // ─── getSeatsByEventId ────────────────────────────────────────────────────────

    @Test
    @DisplayName("getSeatsByEventId: Etkinliğe ait koltuklar listelenmelidir")
    void getSeatsByEventId_ShouldReturnSeatList() {
        // GIVEN
        List<Seat> seatList = List.of(seatEntity);
        given(seatRepository.findByEventId(eventId)).willReturn(seatList);
        given(seatMapper.toResponseDtoList(seatList)).willReturn(List.of(seatResponseDto));

        // WHEN
        List<SeatResponseDto> result = seatService.getSeatsByEventId(eventId);

        // THEN
        assertThat(result).hasSize(1);
        assertThat(result.get(0).getSeatCode()).isEqualTo("A-01");
        assertThat(result.get(0).getStatus()).isEqualTo(SeatStatus.AVAILABLE);

        verify(seatRepository).findByEventId(eventId);
    }

    @Test
    @DisplayName("getSeatsByEventId: Etkinliğe koltuk yoksa boş liste döner")
    void getSeatsByEventId_WhenNoSeats_ShouldReturnEmptyList() {
        // GIVEN
        given(seatRepository.findByEventId(eventId)).willReturn(List.of());
        given(seatMapper.toResponseDtoList(List.of())).willReturn(List.of());

        // WHEN
        List<SeatResponseDto> result = seatService.getSeatsByEventId(eventId);

        // THEN
        assertThat(result).isEmpty();
    }

    // ─── getSeatsByEventIdAndStatus & getSeats ──────────────────────────────────

    @Test
    @DisplayName("getSeatsByEventIdAndStatus: Statüye göre sayfalı koltuklar getirilir")
    void getSeatsByEventIdAndStatus_ShouldReturnPagedDtos() {
        // GIVEN
        PageRequest pageable = PageRequest.of(0, 10);
        Page<Seat> seatPage = new PageImpl<>(List.of(seatEntity), pageable, 1);
        given(seatRepository.findByEventIdAndStatus(eventId, SeatStatus.AVAILABLE, pageable)).willReturn(seatPage);
        given(seatMapper.toResponseDto(seatEntity)).willReturn(seatResponseDto);

        // WHEN
        Page<SeatResponseDto> result = seatService.getSeatsByEventIdAndStatus(eventId, SeatStatus.AVAILABLE, pageable);

        // THEN
        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getContent().get(0).getSeatCode()).isEqualTo("A-01");
    }

    @Test
    @DisplayName("getSeats: İsteğe bağlı filtrelerle (eventId ve status) sayfalı koltukları döner")
    void getSeats_WithFilters_ShouldReturnPagedDtos() {
        // GIVEN
        PageRequest pageable = PageRequest.of(0, 10);
        Page<Seat> seatPage = new PageImpl<>(List.of(seatEntity), pageable, 1);
        given(seatRepository.findByEventIdAndStatus(eventId, SeatStatus.AVAILABLE, pageable)).willReturn(seatPage);
        given(seatMapper.toResponseDto(seatEntity)).willReturn(seatResponseDto);

        // WHEN
        Page<SeatResponseDto> result = seatService.getSeats(eventId, SeatStatus.AVAILABLE, pageable);

        // THEN
        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getContent().get(0).getSeatCode()).isEqualTo("A-01");
    }

    // ─── getSeatById ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("getSeatById: Mevcut ID ile koltuk başarıyla getirilir")
    void getSeatById_WhenSeatExists_ShouldReturnDto() {
        // GIVEN
        given(seatRepository.findById(seatId)).willReturn(Optional.of(seatEntity));
        given(seatMapper.toResponseDto(seatEntity)).willReturn(seatResponseDto);

        // WHEN
        SeatResponseDto result = seatService.getSeatById(seatId);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.getId()).isEqualTo(seatId);
        assertThat(result.getPrice()).isEqualByComparingTo(BigDecimal.valueOf(250.00));
    }

    @Test
    @DisplayName("getSeatById: Olmayan ID ile SEAT_NOT_FOUND fırlatılır")
    void getSeatById_WhenSeatNotFound_ShouldThrowBaseException() {
        // GIVEN
        given(seatRepository.findById(seatId)).willReturn(Optional.empty());

        // WHEN + THEN
        assertThatThrownBy(() -> seatService.getSeatById(seatId))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_NOT_FOUND));
    }

    // ─── countAvailableSeats ─────────────────────────────────────────────────────

    @Test
    @DisplayName("countAvailableSeats: Etkinlikteki müsait koltuk sayısı doğru döner")
    void countAvailableSeats_ShouldReturnCount() {
        // GIVEN: 100 müsait koltuk var
        given(seatRepository.countByEventIdAndStatus(eventId, SeatStatus.AVAILABLE))
                .willReturn(100L);

        // WHEN
        long count = seatService.countAvailableSeats(eventId);

        // THEN
        assertThat(count).isEqualTo(100L);

        verify(seatRepository).countByEventIdAndStatus(eventId, SeatStatus.AVAILABLE);
    }

    @Test
    @DisplayName("countAvailableSeats: Hiç müsait koltuk yoksa 0 döner")
    void countAvailableSeats_WhenNoneAvailable_ShouldReturnZero() {
        // GIVEN: Tüm koltuklar satılmış
        given(seatRepository.countByEventIdAndStatus(eventId, SeatStatus.AVAILABLE))
                .willReturn(0L);

        // WHEN
        long count = seatService.countAvailableSeats(eventId);

        // THEN
        assertThat(count).isZero();
    }

    // ─── updateSeatStatus ────────────────────────────────────────────────────────

    @Test
    @DisplayName("updateSeatStatus: Koltuk BLOCKED statüsüne başarıyla geçirilir")
    void updateSeatStatus_WhenBlockRequested_ShouldUpdateToBlocked() {
        // GIVEN
        SeatStatusChangeRequestDto request = SeatStatusChangeRequestDto.builder()
                .targetStatus(SeatStatus.BLOCKED)
                .build();
        seatEntity.setStatus(SeatStatus.AVAILABLE);
        seatEntity.initSeatState();

        given(seatRepository.findById(seatId)).willReturn(Optional.of(seatEntity));
        given(seatRepository.save(seatEntity)).willReturn(seatEntity);
        given(seatMapper.toResponseDto(seatEntity)).willReturn(
                SeatResponseDto.builder().id(seatId).status(SeatStatus.BLOCKED).build());

        // WHEN
        SeatResponseDto result = seatService.updateSeatStatus(seatId, request);

        // THEN
        assertThat(result.getStatus()).isEqualTo(SeatStatus.BLOCKED);
        assertThat(seatEntity.getStatus()).isEqualTo(SeatStatus.BLOCKED);
        verify(seatRepository).save(seatEntity);
        verify(seatLockService).evictHoldKey(seatId);
    }

    @Test
    @DisplayName("updateSeatStatus: Koltuk AVAILABLE statüsüne (unblock) başarıyla geçirilir")
    void updateSeatStatus_WhenUnblockRequested_ShouldUpdateToAvailable() {
        // GIVEN
        SeatStatusChangeRequestDto request = SeatStatusChangeRequestDto.builder()
                .targetStatus(SeatStatus.AVAILABLE)
                .build();
        seatEntity.setStatus(SeatStatus.BLOCKED);
        seatEntity.initSeatState();

        given(seatRepository.findById(seatId)).willReturn(Optional.of(seatEntity));
        given(seatRepository.save(seatEntity)).willReturn(seatEntity);
        given(seatMapper.toResponseDto(seatEntity)).willReturn(
                SeatResponseDto.builder().id(seatId).status(SeatStatus.AVAILABLE).build());

        // WHEN
        SeatResponseDto result = seatService.updateSeatStatus(seatId, request);

        // THEN
        assertThat(result.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
        assertThat(seatEntity.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
        verify(seatRepository).save(seatEntity);
        verify(seatLockService).evictHoldKey(seatId);
    }

    @Test
    @DisplayName("updateSeatStatus: İdari uç noktadan SOLD atanmaya çalışıldığında INVALID_SEAT_STATE_TRANSITION")
    void updateSeatStatus_WhenDirectSoldAttempted_ShouldThrowBaseException() {
        // GIVEN
        SeatStatusChangeRequestDto request = SeatStatusChangeRequestDto.builder()
                .targetStatus(SeatStatus.SOLD)
                .build();
        seatEntity.setStatus(SeatStatus.AVAILABLE);
        seatEntity.initSeatState();

        given(seatRepository.findById(seatId)).willReturn(Optional.of(seatEntity));

        // WHEN + THEN
        assertThatThrownBy(() -> seatService.updateSeatStatus(seatId, request))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.INVALID_SEAT_STATE_TRANSITION));
        verify(seatLockService, never()).evictHoldKey(any());
    }

    @Test
    @DisplayName("updateSeatStatus: Olmayan koltuk ID'si ile SEAT_NOT_FOUND fırlatılır")
    void updateSeatStatus_WhenSeatNotFound_ShouldThrowBaseException() {
        // GIVEN
        SeatStatusChangeRequestDto request = SeatStatusChangeRequestDto.builder()
                .targetStatus(SeatStatus.BLOCKED)
                .build();
        given(seatRepository.findById(seatId)).willReturn(Optional.empty());

        // WHEN + THEN
        assertThatThrownBy(() -> seatService.updateSeatStatus(seatId, request))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_NOT_FOUND));
        verify(seatLockService, never()).evictHoldKey(any());
    }
}

