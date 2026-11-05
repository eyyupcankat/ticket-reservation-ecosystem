package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.ticket.mapper.TicketMapper;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * TicketService'in production implementasyonu.
 *
 * <p>Bu aşamada temel satın alma ve iade akışları kurulur.
 * Aşama 5'te Redisson distributed lock ve @Idempotent eklenecek.
 * Aşama 6'da Saga, Outbox ve Iyzico entegrasyonu bu servisi genişletecek.
 *
 * <p>Önemli Not - QR Hash: Bu aşamada UUID.randomUUID() ile basit bir hash üretilir.
 * Production'da ZXing tabanlı gerçek QR üretimi Aşama 6.5'te devreye girer.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TicketServiceImpl implements TicketService {

    private final TicketRepository ticketRepository;
    private final SeatRepository seatRepository;
    private final EventRepository eventRepository;
    private final UserRepository userRepository;
    private final TicketMapper ticketMapper;

    /**
     * Bilet satın alma.
     *
     * <p>İş akışı adımları:
     * 1. Kullanıcı kontrolü    → USER_NOT_FOUND
     * 2. Koltuk kontrolü       → SEAT_NOT_FOUND
     * 3. Etkinlik kontrolü     → EVENT_NOT_FOUND
     * 4. Koltuk müsaitlik ktr. → SEAT_ALREADY_RESERVED (LOCKED veya SOLD)
     * 5. Koltuğu SOLD yap      → JPA dirty checking ile otomatik UPDATE
     * 6. Ticket entity oluştur → QR hash, fiyat, statü COMPLETED
     * 7. Ticket kaydet         → DB'ye yaz
     *
     * <p>@Transactional: Koltuk güncelleme (5) ve ticket kayıt (7) aynı atomik birim.
     * Biri başarısız olursa ikisi de rollback edilir → Tutarsız veri oluşmaz.
     */
    @Override
    @Transactional
    public TicketResponseDto purchaseTicket(TicketPurchaseRequestDto requestDto) {
        // Adım 1: Kullanıcı var mı?
        userRepository.findById(requestDto.getUserId())
                .orElseThrow(() -> new BaseException(MessageType.USER_NOT_FOUND, "id", requestDto.getUserId().toString()));

        // Adım 2: Koltuk var mı?
        Seat seat = seatRepository.findById(requestDto.getSeatId())
                .orElseThrow(() -> new BaseException(MessageType.SEAT_NOT_FOUND, "id", requestDto.getSeatId().toString()));

        // Adım 3: Etkinlik var mı?
        Event event = eventRepository.findById(requestDto.getEventId())
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", requestDto.getEventId().toString()));

        // Adım 4: Koltuk müsait mi?
        // LOCKED: Başka biri ödeme ekranında (10 dk kilit), SOLD: Zaten satıldı
        if (SeatStatus.LOCKED.equals(seat.getStatus()) || SeatStatus.SOLD.equals(seat.getStatus())) {
            throw new BaseException(MessageType.SEAT_ALREADY_RESERVED, seat.getSeatCode());
        }

        // Adım 5: Koltuğu SOLD yap (JPA dirty checking → transaction commit'te UPDATE)
        seat.setStatus(SeatStatus.SOLD);

        // Adım 6: QR Hash üret (Bu aşamada basit; Aşama 6.5'te ZXing ile gerçek QR)
        String qrHash = UUID.randomUUID().toString();

        // Adım 7: Ticket oluştur ve kaydet
        Ticket ticket = Ticket.builder()
                .userId(requestDto.getUserId())
                .seatId(seat.getId())
                .eventId(event.getId())
                .purchasePrice(seat.getPrice())    // Fiyat client'tan değil, seat'ten alınır (Güvenlik)
                .qrCodeHash(qrHash)
                .status(TicketStatus.COMPLETED)
                .build();

        Ticket savedTicket = ticketRepository.save(ticket);
        log.info("Ticket purchased id=[{}] user=[{}] seat=[{}] event=[{}]",
                savedTicket.getId(), requestDto.getUserId(), seat.getSeatCode(), event.getName());

        // Zenginleştirilmiş DTO: eventName, venueName, seatCode ayrı alanlar
        return ticketMapper.toDetailedResponseDto(
                savedTicket,
                event.getName(),
                event.getDate(),
                event.getVenueName() != null ? event.getVenueName() : "N/A",
                seat.getSeatCode()
        );
    }

    /**
     * ID ile bilet getirir.
     */
    @Override
    @Transactional(readOnly = true)
    public TicketResponseDto getTicketById(UUID id) {
        Ticket ticket = ticketRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.TICKET_NOT_FOUND, "id", id.toString()));
        return ticketMapper.toResponseDto(ticket);
    }

    /**
     * Kullanıcıya ait biletleri sayfalı getirir.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<TicketResponseDto> getTicketsByUserId(UUID userId, Pageable pageable) {
        return ticketRepository.findByUserId(userId, pageable)
                .map(ticketMapper::toResponseDto);
    }

    /**
     * Bir etkinliğe ait biletleri sayfalı getirir.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<TicketResponseDto> getTicketsByEventId(UUID eventId, Pageable pageable) {
        return ticketRepository.findByEventId(eventId, pageable)
                .map(ticketMapper::toResponseDto);
    }

    /**
     * İade talebini başlatır.
     *
     * <p>İş Kuralı: Yalnızca COMPLETED biletler iade alabilir.
     * Statü REFUND_PENDING'e geçirilir; bu durum asenkron bir sürecin başladığını işaret eder.
     * Gerçek ödeme iadesi (Iyzico) Aşama 6'da Saga/Outbox pattern ile yapılacak.
     *
     * <p>JPA Dirty Checking: ticket.setStatus() çağrıldıktan sonra explicit save() gerekmez;
     * transaction commit'te Hibernate otomatik UPDATE atar.
     */
    @Override
    @Transactional
    public TicketResponseDto initiateRefund(UUID ticketId) {
        Ticket ticket = ticketRepository.findById(ticketId)
                .orElseThrow(() -> new BaseException(MessageType.TICKET_NOT_FOUND, "id", ticketId.toString()));

        // İş Kuralı: Sadece COMPLETED bilet iade alabilir
        if (!TicketStatus.COMPLETED.equals(ticket.getStatus())) {
            throw new BaseException(MessageType.PAYMENT_FAILED,
                    ticketId.toString(),
                    "Only COMPLETED tickets can be refunded. Current status: " + ticket.getStatus());
        }

        ticket.setStatus(TicketStatus.REFUND_PENDING);
        log.info("Refund initiated for ticket id=[{}]", ticketId);
        return ticketMapper.toResponseDto(ticket);
    }
}

