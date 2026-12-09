package com.eyyupcankat.ticketreservation.report.service.impl;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.event.service.EventService;
import com.eyyupcankat.ticketreservation.report.dto.EventReportCreateRequestDto;
import com.eyyupcankat.ticketreservation.report.dto.EventReportResponseDto;
import com.eyyupcankat.ticketreservation.report.entity.EventReport;
import com.eyyupcankat.ticketreservation.report.enums.ReportStatus;
import com.eyyupcankat.ticketreservation.report.mapper.EventReportMapper;
import com.eyyupcankat.ticketreservation.report.repository.EventReportRepository;
import com.eyyupcankat.ticketreservation.report.service.EventReportService;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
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
 * Topluluk Tabanlı Güvenlik & Fraud Bildirim Servisi implementasyonu.
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * Kullanıcıların şüpheli, sahte veya yanıltıcı etkinlikleri bildirmesini sağlar.
 * Bildirilen şikayet sayısı belirlenen eşik değerine ulaştığında, insan müdahalesi veya admin
 * onayı beklenmeksizin etkinlik State Pattern kullanılarak anında SUSPENDED durumuna geçirilir
 * ve bilet satışı dondurulur (Fail-Secure).
 *
 * <p><b>Anti-Sabotaj & Doğrulanmış Müşteri Koruması (Anti-Sybil Defense):</b>
 * Otomatik askıya almayı tetikleyen eşik denetiminde (>= 5 rapor), yalnızca o etkinliğe gerçekten
 * bilet satın almış olan doğrulanmış müşterilerin ({@code isVerifiedBuyer = true}) şikayetleri sayılır.
 * Bilet almamış dış kullanıcıların şikayetleri de admin incelemesi için kaydedilir fakat otomatik
 * askıya almayı doğrudan tetikleyemez. Böylece rakip organizatörlerin sahte bot hesaplarla etkinlik
 * sabote etmesi engellenir.
 *
 * <p><b>Şeffaflık & KVKK / İftira Koruması:</b>
 * Raporları Admin'in yanı sıra etkinliği düzenleyen Organizatör de inceleyebilir; ancak organizatörün
 * şikayet eden müşterilere misilleme yapmasını engellemek adına organizatör sorgularında
 * {@code reporterId} maskelenir (null set edilir).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EventReportServiceImpl implements EventReportService {

    public static final int AUTO_SUSPENSION_REPORT_THRESHOLD = 5;

    private final EventReportRepository eventReportRepository;
    private final EventRepository eventRepository;
    private final EventService eventService;
    private final UserRepository userRepository;
    private final TicketRepository ticketRepository;
    private final SecurityService securityService;
    private final EventReportMapper eventReportMapper;

    @Override
    @Transactional
    public EventReportResponseDto reportEvent(UUID eventId, EventReportCreateRequestDto dto, String userEmail) {
        User user = userRepository.findByEmailIgnoreCase(userEmail)
                .orElseThrow(() -> new BaseException(MessageType.USER_NOT_FOUND, "email", userEmail));

        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", eventId.toString()));

        // Mükerrer şikayet denetimi
        if (eventReportRepository.existsByEventIdAndReporterId(eventId, user.getId())) {
            log.warn("Fail-Secure: User [{}] already reported event [{}]", user.getId(), eventId);
            throw new BaseException(MessageType.EVENT_ALREADY_REPORTED, eventId.toString());
        }

        // Bilet Satın Alma Doğrulaması (Doğrulanmış Müşteri Şikayeti)
        boolean isVerifiedBuyer = ticketRepository.existsByUserIdAndEventId(user.getId(), eventId);

        EventReport report = eventReportMapper.toEntity(dto);
        report.setEventId(eventId);
        report.setReporterId(user.getId());
        report.setStatus(ReportStatus.PENDING);
        report.setVerifiedBuyer(isVerifiedBuyer);

        EventReport savedReport = eventReportRepository.save(report);
        log.info("Event report submitted id=[{}] event=[{}] reporter=[{}] isVerifiedBuyer=[{}] reason=[{}]",
                savedReport.getId(), eventId, user.getId(), isVerifiedBuyer, dto.getReason());

        // Otomasyon Kuralı (Sybil / Fake Sabotage Koruması):
        // Yalnızca etkinliğe bilet satın almış doğrulanmış müşterilerden gelen bekleyen şikayetler eşiği tetikler.
        long verifiedPendingReportsCount = eventReportRepository
                .countByEventIdAndStatusAndIsVerifiedBuyer(eventId, ReportStatus.PENDING, true);

        if (verifiedPendingReportsCount >= AUTO_SUSPENSION_REPORT_THRESHOLD) {
            if (EventStatus.PUBLISHED.equals(event.getStatus())) {
                String suspensionReason = "Otomatik güvenlik eşiği aşıldı: " + verifiedPendingReportsCount
                        + " adet doğrulanmış biletli müşteri şikayeti.";
                // DDD sınırı ve Spring @CacheEvict AOP proxy'sinin devreye girmesi için
                // eventRepository.save(...) yerine EventService üzerinden askıya alma tetiklenir.
                eventService.suspendEventForFraud(eventId, suspensionReason);
            }
        }

        return eventReportMapper.toResponseDto(savedReport);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<EventReportResponseDto> getReportsByEventId(UUID eventId, Pageable pageable) {
        if (!eventRepository.existsById(eventId)) {
            throw new BaseException(MessageType.EVENT_NOT_FOUND, "id", eventId.toString());
        }

        User currentUser = securityService.getAuthenticatedUser();
        boolean isAdmin = Role.ADMIN.equals(currentUser.getRole());

        return eventReportRepository.findByEventId(eventId, pageable)
                .map(report -> {
                    EventReportResponseDto dto = eventReportMapper.toResponseDto(report);
                    if (!isAdmin) {
                        // Organizatör incelemesinde KVKK ve iftira/misilleme koruması için şikayetçi kimliği maskelenir
                        dto.setReporterId(null);
                    }
                    return dto;
                });
    }
}
