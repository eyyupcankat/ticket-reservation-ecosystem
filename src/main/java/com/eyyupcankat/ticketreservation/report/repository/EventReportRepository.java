package com.eyyupcankat.ticketreservation.report.repository;

import com.eyyupcankat.ticketreservation.report.entity.EventReport;
import com.eyyupcankat.ticketreservation.report.enums.ReportStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * EventReport entity'si için Spring Data JPA veri erişim arayüzü.
 *
 * <p><b>Mimarideki Rolü:</b>
 * Topluluk şikayetlerinin veritabanında yönetilmesini, aynı kullanıcının tekilliğinin doğrulanmasını
 * ve otomatik askıya alma eşik değerinin (count >= 5) hızlıca sorgulanmasını sağlar.
 */
@Repository
public interface EventReportRepository extends JpaRepository<EventReport, UUID> {

    /**
     * Kullanıcının aynı etkinliği daha önce şikayet edip etmediğini kontrol eder.
     *
     * @param eventId    etkinlik ID'si
     * @param reporterId şikayet eden kullanıcının ID'si
     * @return daha önce şikayet edilmişse true, edilmemişse false
     */
    boolean existsByEventIdAndReporterId(UUID eventId, UUID reporterId);

    /**
     * Belirtilen etkinlik için belirli bir statüdeki (örneğin PENDING) şikayet sayısını döner.
     *
     * @param eventId etkinlik ID'si
     * @param status  şikayet durumu
     * @return şikayet adedi
     */
    long countByEventIdAndStatus(UUID eventId, ReportStatus status);

    /**
     * Belirtilen etkinlik için doğrulanmış biletli müşterilerden gelen bekleyen şikayet sayısını döner.
     *
     * @param eventId         etkinlik ID'si
     * @param status          şikayet durumu (örneğin PENDING)
     * @param isVerifiedBuyer bilet sahibi doğrulama bayrağı
     * @return doğrulanmış şikayet adedi
     */
    long countByEventIdAndStatusAndIsVerifiedBuyer(UUID eventId, ReportStatus status, boolean isVerifiedBuyer);

    /**
     * Etkinliğe ait tüm şikayetleri sayfalı olarak döner.
     *
     * @param eventId  etkinlik ID'si
     * @param pageable sayfalama parametreleri
     * @return sayfalanmış şikayet listesi
     */
    Page<EventReport> findByEventId(UUID eventId, Pageable pageable);

    /**
     * Etkinliğe ait tüm şikayetleri liste olarak döner.
     *
     * @param eventId etkinlik ID'si
     * @return şikayet listesi
     */
    List<EventReport> findByEventId(UUID eventId);
}

