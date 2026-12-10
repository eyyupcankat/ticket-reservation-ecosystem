package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.TicketRefundRequestedEventPayload;
import com.eyyupcankat.ticketreservation.payment.enums.PayoutStatus;
import com.eyyupcankat.ticketreservation.ticket.dto.RefundRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketFilterRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxStatus;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.ticket.mapper.TicketMapper;
import com.eyyupcankat.ticketreservation.ticket.repository.OutboxEventRepository;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.eyyupcankat.ticketreservation.ticket.specification.TicketSpecification;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * TicketService'in production implementasyonu.
 *
 * <p>İş Kuralları ve Güvenlik:
 * <ul>
 *   <li><b>3 Fazlı Satın Alma Saga Delegasyonu (DIP &amp; SRP):</b> Bilet satın alma orkestrasyonu
 *       {@link OrderSagaOrchestrator} arayüzüne delege edilir. Böylece {@code TicketServiceImpl}
 *       dağıtık kilit, ödeme ağ geçidi ve telafi (compensation) detaylarından arındırılır.</li>
 *   <li>Criteria API ile birleşik bilet filtreleme ({@link TicketSpecification}).</li>
 *   <li>Etkinlik bazlı bilet aramada rol denetimi: Organizatör/Admin tüm biletleri, son kullanıcı yalnızca kendi biletlerini görür.</li>
 *   <li><b>Asenkron İade Başlatma (Transactional Outbox):</b> Yalnızca {@link TicketStatus#COMPLETED} ve
 *       {@link PayoutStatus#HELD} durumundaki uygun etkinlik biletleri {@link TicketStatus#REFUND_PENDING}
 *       statüsüne alınır ve aynı veritabanı transaction'ında {@link OutboxEventType#TICKET_REFUND_REQUESTED}
 *       olayı yazılarak HTTP isteği harici ödeme ağ geçidi çağrısından izole edilir.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TicketServiceImpl implements TicketService {

    private static final String AGGREGATE_TYPE_TICKET = "TICKET";
    private static final String DEFAULT_CURRENCY = "TRY";
    private static final String DEFAULT_REFUND_REASON = "USER_REQUESTED";

    private final TicketRepository ticketRepository;
    private final EventRepository eventRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final TicketMapper ticketMapper;
    private final SecurityService securityService;
    private final OrderSagaOrchestrator orderSagaOrchestrator;
    private final ObjectMapper objectMapper;

    /**
     * Bilet satın alma talebini 3 fazlı Saga orkestratörüne ({@link OrderSagaOrchestrator}) delege eder.
     *
     * <p><b>Mimarideki Rolü (DIP):</b> Satın alma sırasındaki kısa mutex, harici ödeme çağrısı,
     * kesinleştirme ve telafi adımları {@code OrderSagaOrchestrator} sözleşmesi üzerinden yürütülür;
     * bu metot kasıtlı olarak {@code @Transactional} açmaz (Zero Lock/TX Starvation).
     *
     * @param requestDto satın alma payload'ı (userId, seatId, eventId, cardToken, currency)
     * @return oluşturulan ve kesinleştirilen biletin detaylı DTO'su
     */
    @Override
    public TicketResponseDto purchaseTicket(TicketPurchaseRequestDto requestDto) {
        return orderSagaOrchestrator.purchaseTicket(requestDto);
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
     * Tamamlanmış bir bilet için asenkron iade sürecini başlatır.
     *
     * <p><b>Mimarideki Rolü ve Akış:</b>
     * <ol>
     *   <li><b>Bilet Durum Doğrulaması:</b> Yalnızca {@link TicketStatus#COMPLETED} statüsündeki
     *       biletler iade edilebilir. {@code PENDING} biletlerin yaşam döngüsü Stage 6.5a Saga ve
     *       {@code StalePendingTicketScheduler} tarafından yönetildiği için legacy {@code PENDING -> CANCELLED}
     *       dalı kaldırılmıştır; {@code COMPLETED} dışındaki tüm durumlar
     *       {@link MessageType#TICKET_NOT_ELIGIBLE_FOR_REFUND} (409) ile reddedilir.</li>
     *   <li><b>Escrow (Hakediş) Koruması:</b> Organizatör hakedişi hâlâ emanette ({@link PayoutStatus#HELD})
     *       olmalıdır. {@code APPROVED}, {@code FROZEN} veya {@code REFUNDED} durumunda
     *       {@link MessageType#TICKET_PAYOUT_ALREADY_APPROVED} (409) fırlatılır.</li>
     *   <li><b>Etkinlik Durumu ve Tarih Kuralları:</b>
     *       <ul>
     *         <li>{@link EventStatus#PUBLISHED}: Yalnızca etkinlik henüz başlamadıysa ({@code date > now}) izin verilir.</li>
     *         <li>{@link EventStatus#CANCELLED} veya {@link EventStatus#SUSPENDED}: Etkinlik başlangıç tarihinden
     *             bağımsız olarak her zaman izin verilir (iptal/askıya alınan etkinliklerde alıcı korunur).</li>
     *         <li>{@link EventStatus#COMPLETED}, {@link EventStatus#DRAFT} veya diğer durumlar:
     *             {@link MessageType#EVENT_NOT_ELIGIBLE_FOR_REFUND} (409) ile reddedilir.</li>
     *       </ul>
     *   </li>
     *   <li><b>Transactional Outbox Atomik Yazımı:</b> Bilet {@link TicketStatus#REFUND_PENDING}
     *       statüsüne çekilir ve aynı PostgreSQL transaction'ında {@link OutboxEventType#TICKET_REFUND_REQUESTED}
     *       olayı kaydedilir. Böylece HTTP yanıtı harici ödeme ağ geçidi gecikmesine takılmaz ve
     *       dual-write tutarsızlığı önlenir.</li>
     * </ol>
     *
     * @param ticketId   iade talebi başlatılacak biletin UUID'si
     * @param requestDto opsiyonel iade gerekçesi içeren istek DTO'su ({@code null} veya boşsa {@code "USER_REQUESTED"} kullanılır)
     * @return {@link TicketStatus#REFUND_PENDING} statüsüne geçirilmiş bilet DTO'su
     * @throws BaseException bilet/etkinlik bulunamazsa, bilet/hakediş/etkinlik iade kurallarına uymuyorsa
     *                       veya Outbox payload serileştirmesi başarısız olursa
     */
    @Override
    @Transactional
    public TicketResponseDto initiateRefund(UUID ticketId, RefundRequestDto requestDto) {
        Ticket ticket = ticketRepository.findById(ticketId)
                .orElseThrow(() -> new BaseException(MessageType.TICKET_NOT_FOUND, "id", ticketId.toString()));

        // 1. Katı bilet statüsü kontrolü: Yalnızca COMPLETED biletler asenkron iade akışına girebilir.
        if (!TicketStatus.COMPLETED.equals(ticket.getStatus())) {
            log.warn("Fail-Secure: Refund rejected for ticket [{}] because status is [{}] (must be COMPLETED)",
                    ticketId, ticket.getStatus());
            throw new BaseException(
                    MessageType.TICKET_NOT_ELIGIBLE_FOR_REFUND,
                    ticketId.toString(),
                    ticket.getStatus()
            );
        }

        // 2. Escrow (hakediş) kilidi kontrolü: Organizatöre aktarılmış veya dondurulmuş tutar iade edilemez.
        if (!PayoutStatus.HELD.equals(ticket.getPayoutStatus())) {
            log.warn("Fail-Secure: Refund rejected for ticket [{}] because payoutStatus is [{}] (must be HELD)",
                    ticketId, ticket.getPayoutStatus());
            throw new BaseException(
                    MessageType.TICKET_PAYOUT_ALREADY_APPROVED,
                    ticketId.toString(),
                    ticket.getPayoutStatus()
            );
        }

        // 3. Etkinlik durumu ve başlangıç tarihi kuralları
        Event event = eventRepository.findById(ticket.getEventId())
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", ticket.getEventId().toString()));
        validateEventEligibilityForRefund(event);

        // 4. Bilet statüsünü REFUND_PENDING yap ve aynı DB transaction'ında Outbox olayını yaz
        ticket.setStatus(TicketStatus.REFUND_PENDING);
        ticketRepository.save(ticket);

        String resolvedReason = (requestDto == null || requestDto.getReason() == null || requestDto.getReason().isBlank())
                ? DEFAULT_REFUND_REASON
                : requestDto.getReason().trim();

        TicketRefundRequestedEventPayload eventPayload = new TicketRefundRequestedEventPayload(
                ticket.getId(),
                ticket.getSeatId(),
                ticket.getEventId(),
                ticket.getUserId(),
                ticket.getPaymentTransId(),
                ticket.getPaymentItemTransId(),
                ticket.getPurchasePrice(),
                DEFAULT_CURRENCY,
                resolvedReason
        );

        OutboxEvent outboxEvent = OutboxEvent.builder()
                .aggregateType(AGGREGATE_TYPE_TICKET)
                .aggregateId(ticket.getId())
                .eventType(OutboxEventType.TICKET_REFUND_REQUESTED)
                .payloadJson(serializeOutboxPayload(eventPayload))
                .status(OutboxStatus.PENDING)
                .priority(0)
                .build();
        outboxEventRepository.save(outboxEvent);

        log.info("Async refund initiated for ticket [{}], event [{}], reason [{}]; OutboxEvent [TICKET_REFUND_REQUESTED] saved",
                ticket.getId(), event.getId(), resolvedReason);

        return ticketMapper.toResponseDto(ticket);
    }

    /**
     * Etkinliğin mevcut yaşam döngüsü durumuna ve başlangıç tarihine göre iade uygunluğunu denetler.
     *
     * <p><b>Kurallar:</b>
     * <ul>
     *   <li>{@link EventStatus#PUBLISHED}: Etkinlik başlangıç tarihi gelecekte olmalıdır.</li>
     *   <li>{@link EventStatus#CANCELLED} / {@link EventStatus#SUSPENDED}: Tarihten bağımsız iade serbesttir.</li>
     *   <li>Diğer tüm durumlar ({@code COMPLETED}, {@code DRAFT} vb.): Fail-secure olarak reddedilir.</li>
     * </ul>
     *
     * @param event iade kontrolü yapılacak etkinlik varlığı
     * @throws BaseException etkinlik iade için uygun değilse ({@link MessageType#EVENT_NOT_ELIGIBLE_FOR_REFUND})
     */
    private void validateEventEligibilityForRefund(Event event) {
        EventStatus status = event.getStatus();

        if (EventStatus.PUBLISHED.equals(status)) {
            if (event.getDate() == null || !event.getDate().isAfter(LocalDateTime.now())) {
                log.warn("Fail-Secure: Refund rejected for PUBLISHED event [{}] because event has already started (date={})",
                        event.getId(), event.getDate());
                throw new BaseException(
                        MessageType.EVENT_NOT_ELIGIBLE_FOR_REFUND,
                        event.getId().toString(),
                        "Event has already started"
                );
            }
            return;
        }

        // İptal edilen veya askıya alınan etkinliklerde tarih geçmiş olsa dahi alıcıların iade hakkı korunur.
        if (EventStatus.CANCELLED.equals(status) || EventStatus.SUSPENDED.equals(status)) {
            return;
        }

        log.warn("Fail-Secure: Refund rejected for event [{}] in ineligible status [{}]", event.getId(), status);
        throw new BaseException(
                MessageType.EVENT_NOT_ELIGIBLE_FOR_REFUND,
                event.getId().toString(),
                "Refund is not allowed for event in status " + status
        );
    }

    /**
     * Outbox olay yükünü JSON metnine serileştirir; hata durumunda sessizce yutmak yerine
     * fail-secure olarak {@link BaseException} fırlatarak aktif transaction'ı geri alır.
     *
     * @param payload JSON'a dönüştürülecek olay yükü
     * @return serileştirilmiş JSON dizesi
     */
    private String serializeOutboxPayload(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            log.error("Fail-Secure: Failed to serialize outbox payload of type [{}]",
                    payload.getClass().getSimpleName(), ex);
            throw new BaseException(MessageType.GENERAL_EXCEPTION);
        }
    }
}
