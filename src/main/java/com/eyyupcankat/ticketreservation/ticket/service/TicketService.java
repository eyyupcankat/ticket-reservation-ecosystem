package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Service contract for Ticket domain operations.
 *
 * <p>Bu aşamada temel satın alma ve sorgulama akışları tanımlanır.
 * İade (Refund) ve Saga akışı Aşama 6'da ayrı bir OrchestratorService'e taşınacaktır.
 *
 * <p>OCP: Ödeme stratejisi (Iyzico, mock) değiştiğinde bu interface değişmez;
 * yalnızca implementasyon veya enjekte edilen PaymentClient değişir.
 */
public interface TicketService {

    /**
     * Bilet satın alma işlemini başlatır.
     *
     * <p>İş Kuralları (sırasıyla):
     * 1. Kullanıcı sistemde mevcut mu? → USER_NOT_FOUND
     * 2. Koltuk sistemde mevcut mu? → SEAT_NOT_FOUND
     * 3. Etkinlik sistemde mevcut mu? → EVENT_NOT_FOUND
     * 4. Koltuk AVAILABLE statüsünde mi? → SEAT_ALREADY_RESERVED
     * 5. Koltuk SOLD edilmiş mi? → SEAT_ALREADY_RESERVED
     * 6. Koltuk LOCKED edilmiş mi (başkası ödeme ekranında) → SEAT_ALREADY_RESERVED
     *
     * <p>Not: Şu aşamada ödeme gateway entegrasyonu mock'tur; Aşama 6'da Iyzico eklenecek.
     *
     * @param requestDto satın alma payload'ı (userId, seatId, eventId)
     * @return oluşturulan bileti temsil eden DTO
     */
    TicketResponseDto purchaseTicket(TicketPurchaseRequestDto requestDto);

    /**
     * ID ile bilet getirir.
     * İş Kuralı: Bulunamazsa TICKET_NOT_FOUND fırlatılır.
     *
     * @param id bilet UUID
     * @return bilet DTO'su
     */
    TicketResponseDto getTicketById(UUID id);

    /**
     * Kullanıcıya ait biletleri sayfalı getirir.
     *
     * @param userId   kullanıcı UUID
     * @param pageable sayfa bilgisi
     * @return sayfalı TicketResponseDto listesi
     */
    Page<TicketResponseDto> getTicketsByUserId(UUID userId, Pageable pageable);

    /**
     * Bir etkinliğe ait biletleri sayfalı getirir.
     *
     * @param eventId  etkinlik UUID
     * @param pageable sayfa bilgisi
     * @return sayfalı TicketResponseDto listesi
     */
    Page<TicketResponseDto> getTicketsByEventId(UUID eventId, Pageable pageable);

    /**
     * İade talebini başlatır.
     * İş Kuralı: Yalnızca COMPLETED statüsündeki biletler iade alabilir.
     * Statü REFUND_PENDING'e geçirilir; asenkron akış Aşama 6'da eklenir.
     *
     * @param ticketId iade edilecek bilet UUID
     * @return güncellenmiş bilet DTO'su
     */
    TicketResponseDto initiateRefund(UUID ticketId);
}

