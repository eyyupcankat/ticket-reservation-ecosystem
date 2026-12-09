package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.lock.DistributedLockService;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.seat.service.SeatLockService;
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
 *   <li><b>Dağıtık Kilit &amp; Katı Rezervasyon:</b> Satın alma işleminde {@link DistributedLockService}
 *       mutex'i ({@code lock:seat:{seatId}}) alınır ve {@link TicketPurchaseTransactionDelegate} üzerinden
 *       DB transaction'ı commit edildikten sonra {@link SeatLockService#evictHoldKey(UUID)} ile Redis
 *       {@code hold:seat:{seatId}} anahtarı merkezi olarak temizlenir (DIP).</li>
 *   <li>Criteria API ile birleşik bilet filtreleme ({@link TicketSpecification}).</li>
 *   <li>Etkinlik bazlı bilet aramada rol denetimi: Organizatör/Admin tüm biletleri, son kullanıcı yalnızca kendi biletlerini görür.</li>
 *   <li>İptal/İade ayrımı: COMPLETED bilet REFUND_PENDING statüsüne geçer; PENDING bilet ise doğrudan CANCELLED yapılır ve koltuk AVAILABLE durumuna geri döner.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TicketServiceImpl implements TicketService {

    private static final String LOCK_PREFIX = "lock:seat:";
    private static final long MUTEX_WAIT_TIME_MS = 3000;
    private static final long MUTEX_LEASE_TIME_MS = 5000;

    private final TicketRepository ticketRepository;
    private final SeatRepository seatRepository;
    private final TicketMapper ticketMapper;
    private final SecurityService securityService;
    private final DistributedLockService distributedLockService;
    private final TicketPurchaseTransactionDelegate purchaseTransactionDelegate;
    private final SeatLockService seatLockService;

    /**
     * Bilet satın alma orkestrasyonu.
     *
     * <p>Önce aktif JWT kullanıcısı doğrulanır, ardından {@code lock:seat:{seatId}}
     * dağıtık kilidi altında veritabanı el sıkışması ({@link TicketPurchaseTransactionDelegate})
     * çalıştırılır. Transaction commit edildikten sonra Redis {@code hold:seat:{seatId}}
     * anahtarı temizlenir ve son olarak mutex serbest bırakılır.
     *
     * @param requestDto satın alma payload'ı
     * @return oluşturulan biletin detaylı DTO'su
     */
    @Override
    public TicketResponseDto purchaseTicket(TicketPurchaseRequestDto requestDto) {
        if (requestDto == null
                || requestDto.getSeatId() == null
                || requestDto.getUserId() == null
                || requestDto.getEventId() == null) {
            throw new BaseException(MessageType.INVALID_LOCK_PARAMETER,
                    "Purchase request, userId, seatId and eventId cannot be null");
        }

        // Fail-Fast: Veritabanında olmayan rastgele seatId'ler için Redis'te gereksiz kilit açılmasını önle
        if (!seatRepository.existsById(requestDto.getSeatId())) {
            throw new BaseException(MessageType.SEAT_NOT_FOUND, "id", requestDto.getSeatId().toString());
        }

        User currentUser = securityService.getAuthenticatedUser();
        UUID authenticatedUserId = currentUser.getId();
        boolean isAdmin = Role.ADMIN.equals(currentUser.getRole());

        String mutexKey = LOCK_PREFIX + requestDto.getSeatId();

        return distributedLockService.executeWithLock(
                mutexKey,
                MUTEX_WAIT_TIME_MS,
                MUTEX_LEASE_TIME_MS,
                () -> {
                    TicketResponseDto response = purchaseTransactionDelegate.executePurchaseTransaction(
                            requestDto,
                            authenticatedUserId,
                            isAdmin
                    );

                    // Transaction commit edildikten sonra 10 dakikalık Redis hold kilidini SeatLockService üzerinden merkezi temizle
                    seatLockService.evictHoldKey(requestDto.getSeatId());

                    return response;
                }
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
                // PENDING bilet iptalinde koltuk AVAILABLE'a dönerken Redis'teki bayat hold anahtarı da temizlenir.
                // evictHoldKey Fail-Closed olduğu için Redis hatasında @Transactional rollback ile DB/Redis tutarlılığı korunur.
                seatLockService.evictHoldKey(seat.getId());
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
