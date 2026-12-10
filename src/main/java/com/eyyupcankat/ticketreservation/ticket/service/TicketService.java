package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.ticket.dto.RefundRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketFilterRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Ticket domain operasyonları için servis sözleşmesi.
 *
 * <p><b>SOLID - OCP &amp; DIP:</b> Ödeme stratejisi (Iyzico, mock) veya asenkron iade altyapısı
 * değiştiğinde bu arayüz değişmez; yalnızca somut implementasyon veya enjekte edilen bağımlılıklar değişir.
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
     * Tamamlanmış bir bilet için asenkron iade sürecini başlatır.
     *
     * <p><b>Mimarideki Rolü ve Akış:</b>
     * İstemci isteğini harici ödeme ağ geçidi gecikmelerinden izole etmek için bileti atomik bir
     * veritabanı transaction'ında {@code REFUND_PENDING} statüsüne çeker ve aynı transaction içinde
     * {@code TicketRefundRequestedEvent} Outbox kaydını oluşturur. Gerçek ödeme iadesi ve koltuk
     * serbest bırakma işlemi asenkron Kafka tüketicisi ({@code RefundEventConsumer}) tarafından yürütülür.
     *
     * @param ticketId   iade talebi başlatılacak biletin UUID'si
     * @param requestDto opsiyonel iade gerekçesini taşıyan istek DTO'su ({@code null} olabilir)
     * @return {@code REFUND_PENDING} durumuna geçirilmiş bilet DTO'su
     */
    TicketResponseDto initiateRefund(UUID ticketId, RefundRequestDto requestDto);

    /**
     * Gerekçe gövdesi olmadan varsayılan gerekçeyle ({@code "USER_REQUESTED"}) asenkron iade talebini başlatır.
     *
     * @param ticketId iade talebi başlatılacak biletin UUID'si
     * @return {@code REFUND_PENDING} durumuna geçirilmiş bilet DTO'su
     */
    default TicketResponseDto initiateRefund(UUID ticketId) {
        return initiateRefund(ticketId, null);
    }
}
