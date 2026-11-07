package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.ticket.dto.TicketFilterRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Service contract for Ticket domain operations.
 *
 * <p>OCP: Ödeme stratejisi (Iyzico, mock) değiştiğinde bu interface değişmez;
 * yalnızca implementasyon veya enjekte edilen PaymentClient değişir.
 */
public interface TicketService {

    /**
     * Bilet satın alma işlemini başlatır.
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
     * Dinamik filtre kriterlerine ve kullanıcı rollerine göre biletleri Criteria API ile sayfalı sorgular.
     *
     * @param filter   bilet arama/filtreleme DTO'su
     * @param pageable sayfa ve sıralama bilgisi
     * @return sayfalı TicketResponseDto listesi
     */
    Page<TicketResponseDto> searchTickets(TicketFilterRequestDto filter, Pageable pageable);

    /**
     * İade veya iptal talebini başlatır.
     * İş Kuralı: COMPLETED bilet REFUND_PENDING'e çekilir.
     * PENDING bilet ise doğrudan CANCELLED yapılır ve bağlı koltuk serbest bırakılır (AVAILABLE).
     *
     * @param ticketId işlem yapılacak bilet UUID
     * @return güncellenmiş bilet DTO'su
     */
    TicketResponseDto initiateRefund(UUID ticketId);
}
