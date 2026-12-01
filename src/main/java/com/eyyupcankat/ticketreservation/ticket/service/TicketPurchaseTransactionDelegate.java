package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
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
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Bilet satın alma işleminin veritabanı adımını bağımsız ve atomik bir transaction
 * ({@code Propagation.REQUIRES_NEW}) içinde yürüten yardımcı delegatör bileşenidir.
 *
 * <p><b>Mimarideki Rolü ve Tasarım Kararları:</b>
 * <ul>
 *   <li><b>Transaction-Lock Scope İzolasyonu:</b> Spring {@code @Transactional} sınırının
 *       Redisson dağıtık kilidinin ({@code lock:seat:{seatId}}) içinde kalmasını sağlar.
 *       Böylece veritabanı commit'i tamamlanmadan dağıtık kilit asla serbest bırakılmaz ve
 *       kirli okuma (dirty read / double-booking) engellenir.</li>
 *   <li><b>Katı Rezervasyon Modeli (Strict Hold-Before-Purchase):</b> Bir koltuğun satın alınabilmesi
 *       için önceden {@code LOCKED} statüsüne geçirilmiş olması zorunludur. {@code AVAILABLE} koltuğa
 *       doğrudan satın alma talebi fail-secure olarak reddedilir.</li>
 *   <li><b>Çok Katmanlı Güvenlik El Sıkışması (Security Handshake & IDOR Önleme):</b>
 *       İstekteki {@code userId} hem aktif JWT kullanıcısıyla (veya ADMIN yetkisiyle) hem de
 *       koltuğu kilitleyen {@code seat.lockedBy} değeriyle eşleşmek zorundadır.</li>
 *   <li><b>Son Savunma Hattı ({@code @Version}):</b> {@code seatRepository.save(seat)} çağrısı,
 *       Hibernate'in {@code WHERE id = ? AND version = ?} kontrolünü tetikleyerek dağıtık kilidin
 *       aşıldığı olağanüstü senaryolarda dahi {@code OptimisticLockException} üretir.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TicketPurchaseTransactionDelegate {

    private final TicketRepository ticketRepository;
    private final SeatRepository seatRepository;
    private final EventRepository eventRepository;
    private final UserRepository userRepository;
    private final TicketMapper ticketMapper;

    /**
     * Dağıtık kilit koruması altında koltuk el sıkışmasını doğrular, koltuğu {@code SOLD}
     * statüsüne geçirir ve bileti atomik bir veritabanı transaction'ında kaydeder.
     *
     * @param requestDto          satın alma istek bilgileri (userId, seatId, eventId)
     * @param authenticatedUserId JWT oturumundan doğrulanan aktif kullanıcının UUID'si
     * @param isAdmin             aktif kullanıcının ADMIN rolüne sahip olup olmadığı
     * @return oluşturulan biletin detaylı yanıt DTO'su
     * @throws BaseException kullanıcı/koltuk/etkinlik bulunamazsa, etkinlik yayında değilse,
     *                       IDOR ihlali varsa, koltuk kilitli değilse, kilit süresi dolmuşsa veya
     *                       koltuk başka kullanıcı tarafından kilitlenmişse
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public TicketResponseDto executePurchaseTransaction(
            TicketPurchaseRequestDto requestDto,
            UUID authenticatedUserId,
            boolean isAdmin) {

        // 1. Güvenlik ve IDOR Denetimi: JWT kullanıcısı kendi adına işlem yapabilir (ADMIN hariç)
        if (!isAdmin && (authenticatedUserId == null || !authenticatedUserId.equals(requestDto.getUserId()))) {
            log.warn("Fail-Secure IDOR attempt: Authenticated user [{}] tried to purchase ticket for user [{}]",
                    authenticatedUserId, requestDto.getUserId());
            throw new BaseException(MessageType.ACCESS_DENIED);
        }

        // 2. Temel Varlık Kontrolleri
        userRepository.findById(requestDto.getUserId())
                .orElseThrow(() -> new BaseException(MessageType.USER_NOT_FOUND, "id", requestDto.getUserId().toString()));

        Seat seat = seatRepository.findById(requestDto.getSeatId())
                .orElseThrow(() -> new BaseException(MessageType.SEAT_NOT_FOUND, "id", requestDto.getSeatId().toString()));

        Event event = eventRepository.findById(requestDto.getEventId())
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", requestDto.getEventId().toString()));

        // 2.1 Koltuk-Etkinlik Tutarlılığı (Cross-Event Tampering Koruması)
        if (!event.getId().equals(seat.getEventId())) {
            log.warn("Fail-Secure: Seat [id={}] belongs to event [{}], not requested event [{}]",
                    seat.getId(), seat.getEventId(), event.getId());
            throw new BaseException(MessageType.SEAT_NOT_FOUND, "id", seat.getId().toString());
        }

        // 3. Etkinlik Durum Kontrolü: Yalnızca PUBLISHED etkinliklere bilet kesilebilir
        if (!EventStatus.PUBLISHED.equals(event.getStatus())) {
            log.warn("Fail-Secure: Event [{}] is in status [{}] and not available for ticket purchase",
                    event.getId(), event.getStatus());
            throw new BaseException(
                    MessageType.EVENT_NOT_AVAILABLE_FOR_PURCHASE,
                    event.getId().toString(),
                    event.getStatus().name()
            );
        }

        // 4. Katı Rezervasyon Modeli (Strict Hold-Before-Purchase) & Kilit El Sıkışması
        if (SeatStatus.SOLD.equals(seat.getStatus()) || SeatStatus.BLOCKED.equals(seat.getStatus())) {
            log.warn("Fail-Secure: Seat [id={}] cannot be purchased because status is [{}]",
                    seat.getId(), seat.getStatus());
            throw new BaseException(MessageType.SEAT_ALREADY_RESERVED, seat.getSeatCode());
        }

        if (!SeatStatus.LOCKED.equals(seat.getStatus())) {
            log.warn("Fail-Secure: Direct purchase rejected for seat [id={}] in status [{}]. Must be LOCKED first.",
                    seat.getId(), seat.getStatus());
            throw new BaseException(
                    MessageType.SEAT_NOT_LOCKED_FOR_PURCHASE,
                    seat.getSeatCode(),
                    seat.getStatus().name()
            );
        }

        // 5. Tembel Süre Aşımı Denetimi (Lazy Expiration Check)
        if (seat.isLockExpired()) {
            log.warn("Fail-Secure: Seat [id={}] lock expired at [{}]. Purchase rejected.",
                    seat.getId(), seat.getLockExpiresAt());
            throw new BaseException(MessageType.SEAT_LOCK_EXPIRED, seat.getSeatCode());
        }

        // 6. Kilit Sahipliği Doğrulaması (Handshake)
        if (seat.getLockedBy() == null || !seat.getLockedBy().equals(requestDto.getUserId())) {
            log.warn("Fail-Secure: User [{}] attempted to purchase seat [id={}] locked by [{}]",
                    requestDto.getUserId(), seat.getId(), seat.getLockedBy());
            throw new BaseException(MessageType.SEAT_ALREADY_LOCKED_BY_OTHER, seat.getSeatCode());
        }

        // 7. State Pattern ile Durum Geçişi (LOCKED -> SOLD) ve Kilit Alanlarının Temizlenmesi
        seat.sell();
        seatRepository.save(seat);

        // 8. Bilet Üretimi (Fiyat her zaman DB'deki Seat üzerinden alınır - Price Tampering Koruması)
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
        log.info("Purchase handshake completed: ticket=[{}] user=[{}] seat=[{}] event=[{}]",
                savedTicket.getId(), requestDto.getUserId(), seat.getSeatCode(), event.getName());

        return ticketMapper.toDetailedResponseDto(
                savedTicket,
                event.getName(),
                event.getDate(),
                event.getVenueName(),
                seat.getSeatCode()
        );
    }
}
