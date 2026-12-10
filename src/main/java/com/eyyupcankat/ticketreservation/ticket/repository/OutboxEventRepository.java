package com.eyyupcankat.ticketreservation.ticket.repository;

import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * {@link OutboxEvent} varlığı için Spring Data JPA repository arayüzü.
 *
 * <p>Transactional Outbox deseninde veritabanına yazılmış ancak henüz Kafka'ya aktarılmamış
 * olayların öncelik sıralı ve exponential backoff kurallarına uygun şekilde taranmasını sağlar.
 */
@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    /**
     * Belirtilen statüdeki outbox olaylarını oluşturulma zamanına göre artan sırada getirir.
     * V3 göçünde tanımlanan {@code (status, created_at)} composite indeksini kullanır.
     *
     * @param status   aranan outbox statüsü (örn. {@link OutboxStatus#PENDING})
     * @param pageable sayfalama / batch boyutu limiti
     * @return kronolojik sıradaki outbox olayları listesi
     */
    List<OutboxEvent> findByStatusOrderByCreatedAtAsc(OutboxStatus status, Pageable pageable);

    /**
     * Outbox Poller için işlenmeye hazır olayları öncelik ve FIFO sırasına göre getirir.
     *
     * <p><b>Sorgu Mantığı ve İndeks Kullanımı:</b>
     * <ul>
     *   <li>Yalnızca istenen {@code status} (tipik olarak {@link OutboxStatus#PENDING}) kayıtlarını seçer.</li>
     *   <li>{@code nextRetryAt IS NULL} (ilk deneme) veya {@code nextRetryAt <= :now} (backoff süresi dolmuş)
     *       kayıtları dahil eder; henüz bekleme süresindeki kayıtları atlar.</li>
     *   <li>{@code ORDER BY e.priority DESC, e.createdAt ASC} ile yüksek öncelikli olayların (örn. OTP)
     *       Head-of-Line Blocking yaşamadan öne geçmesini, aynı öncelikteki olayların ise FIFO
     *       sırasıyla işlenmesini sağlar.</li>
     *   <li>V11 göçündeki {@code idx_outbox_status_next_retry_priority_created_at} indeksinden yararlanır.</li>
     * </ul>
     *
     * @param status   taranacak outbox statüsü (örn. {@link OutboxStatus#PENDING})
     * @param now      backoff karşılaştırması için geçerli UTC zaman damgası
     * @param pageable tek poller döngüsünde çekilecek maksimum kayıt sayısı (batch size)
     * @return öncelik ve zaman sırasına göre işlenmeye hazır outbox olayları
     */
    @Query("SELECT e FROM OutboxEvent e "
            + "WHERE e.status = :status "
            + "AND (e.nextRetryAt IS NULL OR e.nextRetryAt <= :now) "
            + "ORDER BY e.priority DESC, e.createdAt ASC")
    List<OutboxEvent> findReadyPendingEvents(
            @Param("status") OutboxStatus status,
            @Param("now") Instant now,
            Pageable pageable
    );

    /**
     * Belirtilen statüdeki tüm outbox olaylarını getirir.
     *
     * @param status aranan outbox statüsü
     * @return eşleşen outbox olayları
     */
    List<OutboxEvent> findByStatus(OutboxStatus status);

    /**
     * Belirli bir domain aggregate kaydına (örn. belirli bir bilet ID'sine) ait tüm outbox olaylarını getirir.
     *
     * @param aggregateType aggregate tipi (örn. {@code "TICKET"})
     * @param aggregateId   aggregate UUID kimliği
     * @return ilgili aggregate'e ait outbox olayları
     */
    List<OutboxEvent> findByAggregateTypeAndAggregateId(String aggregateType, UUID aggregateId);

    /**
     * Belirli bir statüdeki outbox olaylarının sayısını döndürür (izleme ve sağlık metrikleri için).
     *
     * @param status sayılacak outbox statüsü (örn. {@link OutboxStatus#PENDING}, {@link OutboxStatus#FAILED})
     * @return ilgili statüdeki kayıt sayısı
     */
    long countByStatus(OutboxStatus status);
}
