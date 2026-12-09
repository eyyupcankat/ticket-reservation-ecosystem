package com.eyyupcankat.ticketreservation.seat.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatStatusChangeRequestDto;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.mapper.SeatMapper;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;

import java.util.List;
import java.util.UUID;

/**
 * SeatService'in production implementasyonu.
 *
 * <p>
 * Bu sınıf yalnızca okuma ve basit sorgulama operasyonlarını barındırır.
 * Kritik iş mantıkları (kilit alma, durum geçiş - State Pattern, Redisson)
 * ilerleyen
 * aşamalarda ayrı servisler olarak izole edilecektir (SRP).
 *
 * <p>
 * Koltuk yazma işlemleri (toplu oluşturma) SeatGenerationService'e delege
 * edilecektir (SRP).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SeatServiceImpl implements SeatService {

    private final SeatRepository seatRepository;
    private final SeatMapper seatMapper;
    private final SeatLockService seatLockService;

    /**
     * Bir etkinliğe ait tüm koltukları getirir.
     *
     * <p>
     * Not: 50.000 koltuklu etkinliklerde bu metot sayfalama olmadan
     * çağrılmamalıdır.
     * Bu aşama için uygun; büyük veri kümesinde Aşama 2.9 ile SeatGenerationService
     * ve sayfalı endpoint eklenecektir.
     */
    @Override
    @Transactional(readOnly = true)
    public List<SeatResponseDto> getSeatsByEventId(UUID eventId) {
        return seatMapper.toResponseDtoList(
                seatRepository.findByEventId(eventId));
    }

    /**
     * Statüye göre sayfalı koltuk listesi getirir.
     *
     * <p>
     * Kullanım senaryosu: Kullanıcı "Mevcut koltuklar" sekmesini açtığında
     * yalnızca AVAILABLE olanlar gösterilir, SOLD olanlar gizlenir.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<SeatResponseDto> getSeatsByEventIdAndStatus(UUID eventId, SeatStatus status, Pageable pageable) {
        return seatRepository.findByEventIdAndStatus(eventId, status, pageable)
                .map(seatMapper::toResponseDto);
    }

    /**
     * Etkinlik koltuklarını isteğe bağlı statü filtresiyle sayfalı getirir.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<SeatResponseDto> getSeats(UUID eventId, SeatStatus status, Pageable pageable) {
        Page<Seat> seats;
        if (eventId != null && status != null) {
            seats = seatRepository.findByEventIdAndStatus(eventId, status, pageable);
        } else if (eventId != null) {
            seats = seatRepository.findByEventId(eventId, pageable);
        } else if (status != null) {
            seats = seatRepository.findByStatus(status, pageable);
        } else {
            seats = seatRepository.findAll(pageable);
        }
        return seats.map(seatMapper::toResponseDto);
    }

    /**
     * ID ile koltuk getirir.
     *
     * <p>
     * İş Kuralı: Koltuk bulunamazsa SEAT_NOT_FOUND fırlatılır.
     * Seat entity'de @SQLRestriction yoktur (soft-delete uygulanmamıştır),
     * bu nedenle fiziksel kayıt aranır.
     */
    @Override
    @Transactional(readOnly = true)
    public SeatResponseDto getSeatById(UUID id) {
        return seatRepository.findById(id)
                .map(seatMapper::toResponseDto)
                .orElseThrow(() -> new BaseException(MessageType.SEAT_NOT_FOUND, "id", id.toString()));
    }

    /**
     * Bir etkinlikteki müsait koltuk sayısını döner.
     *
     * <p>
     * COUNT sorgusu: Repository'deki countByEventIdAndStatus() JPQL COUNT
     * kullandığından
     * tüm entity'leri bellekte yüklemez → performanslı.
     */
    @Override
    @Transactional(readOnly = true)
    public long countAvailableSeats(UUID eventId) {
        return seatRepository.countByEventIdAndStatus(eventId, SeatStatus.AVAILABLE);
    }

    /**
     * Koltuk statüsünü durum makinesi (State Pattern) kurallarına göre günceller.
     *
     * <p><b>İş Kuralları:</b>
     * <ul>
     *   <li>Organizatör veya Admin yalnızca koltuğu bloke edebilir (BLOCKED) veya blokesini kaldırabilir (AVAILABLE).</li>
     *   <li>LOCKED ve SOLD statüleri doğrudan bu idari uç noktadan verilemez; rezervasyon akışına aittir.</li>
     * </ul>
     *
     * @param id         koltuk UUID
     * @param requestDto hedef statü bilgisi
     * @return güncellenmiş koltuk DTO'su
     */
    @Override
    @Transactional
    public SeatResponseDto updateSeatStatus(UUID id, SeatStatusChangeRequestDto requestDto) {
        Seat seat = seatRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.SEAT_NOT_FOUND, "id", id.toString()));

        SeatStatus targetStatus = requestDto.getTargetStatus();
        SeatStatus currentStatus = seat.getStatus();

        if (SeatStatus.BLOCKED.equals(targetStatus)) {
            seat.block();
        } else if (SeatStatus.AVAILABLE.equals(targetStatus)) {
            seat.unblock();
        } else {
            log.warn("Fail-Secure: Unauthorized administrative transition attempted on seat [{}] to status [{}]", id, targetStatus);
            throw new BaseException(MessageType.INVALID_SEAT_STATE_TRANSITION, currentStatus, targetStatus);
        }

        Seat saved = seatRepository.save(seat);
        // İdari statü değişikliği (BLOCKED/AVAILABLE) sonrası Redis'te kalmış olabilecek hold anahtarını temizle.
        // evictHoldKey Fail-Closed çalıştığından Redis hatası durumunda @Transactional rollback tetiklenir (split-brain önlenir).
        seatLockService.evictHoldKey(id);
        log.info("Seat status updated id=[{}] oldStatus=[{}] newStatus=[{}]", id, currentStatus, saved.getStatus());
        return seatMapper.toResponseDto(saved);
    }
}
