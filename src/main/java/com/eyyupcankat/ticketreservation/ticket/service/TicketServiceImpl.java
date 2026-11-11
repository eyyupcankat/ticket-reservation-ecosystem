package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketFilterRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.ticket.mapper.TicketMapper;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.eyyupcankat.ticketreservation.ticket.specification.TicketSpecification;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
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
 * <p>İş Kuralları ve Güvenlik:
 * <ul>
 *   <li>Koltuk durum ayrımı: SOLD ve LOCKED durumları için özelleştirilmiş istisna mesajları.</li>
 *   <li>Criteria API ile birleşik bilet filtreleme ({@link TicketSpecification}).</li>
 *   <li>Etkinlik bazlı bilet aramada rol denetimi: Organizatör/Admin tüm biletleri, son kullanıcı yalnızca kendi biletlerini görür.</li>
 *   <li>İptal/İade ayrımı: COMPLETED bilet REFUND_PENDING statüsüne geçer; PENDING bilet ise doğrudan CANCELLED yapılır ve koltuk AVAILABLE durumuna geri döner.</li>
 * </ul>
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
    private final SecurityService securityService;

    /**
     * Bilet satın alma.
     */
    @Override
    @Transactional
    public TicketResponseDto purchaseTicket(TicketPurchaseRequestDto requestDto) {
        userRepository.findById(requestDto.getUserId())
                .orElseThrow(() -> new BaseException(MessageType.USER_NOT_FOUND, "id", requestDto.getUserId().toString()));

        Seat seat = seatRepository.findById(requestDto.getSeatId())
                .orElseThrow(() -> new BaseException(MessageType.SEAT_NOT_FOUND, "id", requestDto.getSeatId().toString()));

        Event event = eventRepository.findById(requestDto.getEventId())
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", requestDto.getEventId().toString()));

        // Güvenlik ve İş Kuralı: Yalnızca PUBLISHED statüsündeki etkinliklere bilet satılabilir (Fail-Secure)
        if (!EventStatus.PUBLISHED.equals(event.getStatus())) {
            log.warn("Fail-Secure: Event [{}] is in status [{}] and not available for ticket purchase",
                    event.getId(), event.getStatus());
            throw new BaseException(
                    MessageType.EVENT_NOT_AVAILABLE_FOR_PURCHASE,
                    event.getId().toString(),
                    event.getStatus().name()
            );
        }

        if (SeatStatus.SOLD.equals(seat.getStatus())) {
            throw new BaseException(MessageType.SEAT_ALREADY_RESERVED, seat.getSeatCode());
        }

        if (SeatStatus.LOCKED.equals(seat.getStatus())) {
            throw new BaseException(MessageType.SEAT_NOT_ELIGIBLE_FOR_LOCK, seat.getSeatCode(), "LOCKED");
        }

        seat.setStatus(SeatStatus.SOLD);

        String qrHash = UUID.randomUUID().toString();

        Ticket ticket = Ticket.builder()
                .userId(requestDto.getUserId())
                .seatId(seat.getId())
                .eventId(event.getId())
                .purchasePrice(seat.getPrice())
                .qrCodeHash(qrHash)
                .status(TicketStatus.COMPLETED)
                .build();

        Ticket savedTicket = ticketRepository.save(ticket);
        log.info("Ticket purchased id=[{}] user=[{}] seat=[{}] event=[{}]",
                savedTicket.getId(), requestDto.getUserId(), seat.getSeatCode(), event.getName());

        return ticketMapper.toDetailedResponseDto(
                savedTicket,
                event.getName(),
                event.getDate(),
                event.getVenueName(),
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
     * Biletleri dinamik Criteria API ile ve rol bazlı görünürlük yetkilerine göre sayfalı arar.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<TicketResponseDto> searchTickets(TicketFilterRequestDto filter, Pageable pageable) {
        if (filter == null) {
            filter = new TicketFilterRequestDto();
        }

        User currentUser = securityService.getAuthenticatedUser();

        // 1. Kullanıcı filtresi verilmişse sahiplik denetimi
        if (filter.getUserId() != null && !securityService.isAccountOwner(filter.getUserId())) {
            log.warn("Access denied: User [{}] attempted to access tickets of user [{}]",
                    currentUser.getEmail(), filter.getUserId());
            throw new BaseException(MessageType.ACCESS_DENIED);
        }

        // 2. Etkinlik filtresi verilmişse rol denetimi (Item 10)
        if (filter.getEventId() != null) {
            boolean isOrganizerOrAdmin = Role.ADMIN.equals(currentUser.getRole())
                    || securityService.isEventOrganizer(filter.getEventId());

            if (!isOrganizerOrAdmin) {
                // Standart kullanıcı bu konserin tüm biletlerini göremez, yalnızca kendi biletlerini görebilir
                filter.setUserId(currentUser.getId());
            }
        }

        // 3. Parametresiz çağrıda Admin tüm biletleri, diğer kullanıcılar sadece kendi biletlerini görür
        if (filter.getUserId() == null && filter.getEventId() == null) {
            if (!Role.ADMIN.equals(currentUser.getRole())) {
                filter.setUserId(currentUser.getId());
            }
        }

        Page<Ticket> tickets = ticketRepository.findAll(TicketSpecification.filterBy(filter), pageable);
        return tickets.map(ticketMapper::toResponseDto);
    }

    /**
     * Bilet iptal veya iade talebini başlatır.
     *
     * <p>İş Kuralları:
     * - COMPLETED bilet için: REFUND_PENDING statüsüne geçirilir.
     * - PENDING bilet için: CANCELLED yapılır ve bağlı koltuk tekrar AVAILABLE haline getirilir.
     */
    @Override
    @Transactional
    public TicketResponseDto initiateRefund(UUID ticketId) {
        Ticket ticket = ticketRepository.findById(ticketId)
                .orElseThrow(() -> new BaseException(MessageType.TICKET_NOT_FOUND, "id", ticketId.toString()));

        if (TicketStatus.COMPLETED.equals(ticket.getStatus())) {
            ticket.setStatus(TicketStatus.REFUND_PENDING);
            log.info("Refund initiated for ticket id=[{}]", ticketId);
        } else if (TicketStatus.PENDING.equals(ticket.getStatus())) {
            ticket.setStatus(TicketStatus.CANCELLED);
            Seat seat = seatRepository.findById(ticket.getSeatId()).orElse(null);
            if (seat != null) {
                seat.setStatus(SeatStatus.AVAILABLE);
                log.info("Seat [{}] unlocked and returned to AVAILABLE for cancelled ticket [{}]",
                        seat.getId(), ticketId);
            }
            log.info("Pending ticket [{}] cancelled directly without payment refund", ticketId);
        } else {
            throw new BaseException(MessageType.PAYMENT_FAILED,
                    ticketId.toString(),
                    "Only COMPLETED or PENDING tickets can be refunded or cancelled. Current status: " + ticket.getStatus());
        }

        return ticketMapper.toResponseDto(ticket);
    }
}
