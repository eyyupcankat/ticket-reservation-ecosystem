package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.notification.kafka.dto.PaymentCompensationFailedEventPayload;
import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxStatus;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.ticket.repository.OutboxEventRepository;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Uzun süredir {@link TicketStatus#PENDING} statüsünde asılı kalmış zombi bilet kayıtlarını
 * Keyset Pagination ile tarayıp kayıt bazlı izole kısa transaction'lar içinde temizleyen
 * {@link StalePendingTicketService} implementasyonudur.
 *
 * <p><b>Mimarideki Rolü ve Kritik Tasarım Kararları:</b>
 * <ul>
 *   <li><b>Keyset Pagination (Seek Method):</b> Temizlik sırasında kayıtların statüsü
 *       {@code PENDING -> CANCELLED} olarak değiştiği için klasik {@code OFFSET} sayfalama
 *       kayıt atlamasına (row skipping) neden olur. {@code ORDER BY t.id ASC} + {@code t.id > :lastId}
 *       yaklaşımı deterministik ilerleme, O(1) indeks erişimi ve zehirli kayıt (poison-pill)
 *       durumunda sonsuz döngü koruması sağlar.</li>
 *   <li><b>Kayıt Bazlı İzole Kısa Transaction ({@code PROPAGATION_REQUIRES_NEW}):</b>
 *       {@link #cleanupStalePendingTickets()} metodu kasıtlı olarak {@code @Transactional}
 *       değildir. Her zombi bilet kendi bağımsız {@code REQUIRES_NEW} transaction'ı içinde
 *       yeniden doğrulanır ve güncellenir; böylece uzun süreli bağlantı havuzu kilidi (connection
 *       pool starvation) ve bir kaydın hatasının tüm batch'i geri alması (rollback cascade) önlenir.</li>
 *   <li><b>Eşzamanlı Faz 3a Koruması (Fresh Re-Verification):</b> Batch sorgusu ile izole
 *       transaction arasında başka bir iş parçacığı ödemeyi tamamlayıp bileti {@code COMPLETED}
 *       statüsüne geçirmiş olabilir. Bu nedenle her kayıt transaction içinde veritabanından tekrar
 *       okunur ve yalnızca hâlâ {@code PENDING} ise iptal edilir.</li>
 *   <li><b>Hayalet Çekim Görünürlüğü (Ghost Charge Visibility):</b> Pod çökmesi sırasında Iyzico
 *       tarafında kart çekimi başarıyla gerçekleşmiş olabileceğinden, biletin {@code CANCELLED}
 *       yapılmasıyla <b>aynı atomik transaction</b> içinde {@link OutboxEventType#PAYMENT_COMPENSATION_FAILED}
 *       olayı kaydedilir ve {@code conversationId = ticketId} bilgisiyle kritik hata logu basılır.</li>
 * </ul>
 */
@Slf4j
@Service
public class StalePendingTicketServiceImpl implements StalePendingTicketService {

    static final int BATCH_SIZE = 200;
    static final long DEFAULT_STALE_THRESHOLD_MINUTES = 15L;
    static final String PAYMENT_AGGREGATE_TYPE = "PAYMENT";

    private final TicketRepository ticketRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate requiresNewTransactionTemplate;
    private final long staleThresholdMinutes;

    /**
     * Spring DI tarafından kullanılan ana yapıcı metot.
     * Paylaşımlı singleton {@link TransactionTemplate} bean'ini mutasyona uğratmamak için
     * {@link PlatformTransactionManager} üzerinden bu servise özel
     * {@link TransactionDefinition#PROPAGATION_REQUIRES_NEW} yapılandırmalı bir
     * {@link TransactionTemplate} örneği oluşturur.
     *
     * @param ticketRepository      zombi biletleri sorgulamak ve güncellemek için repository
     * @param outboxEventRepository hayalet çekim alarm olaylarını kalıcılaştırmak için repository
     * @param objectMapper          {@link PaymentCompensationFailedEventPayload} JSON serileştiricisi
     * @param transactionManager    kayıt bazlı {@code REQUIRES_NEW} transaction yöneticisi
     * @param staleThresholdMinutes biletin zombi sayılması için geçmesi gereken dakika eşiği (varsayılan: 15)
     */
    @Autowired
    public StalePendingTicketServiceImpl(
            TicketRepository ticketRepository,
            OutboxEventRepository outboxEventRepository,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            @Value("${app.ticket.stale-pending-threshold-minutes:15}") long staleThresholdMinutes) {
        this(
                ticketRepository,
                outboxEventRepository,
                objectMapper,
                createRequiresNewTransactionTemplate(transactionManager),
                staleThresholdMinutes
        );
    }

    /**
     * Birim testlerinde özel/mock {@link TransactionTemplate} enjekte edilebilmesini sağlayan
     * paket-içi (package-private) yapıcı metot.
     *
     * @param ticketRepository               bilet repository'si
     * @param outboxEventRepository          outbox repository'si
     * @param objectMapper                   JSON serileştirici
     * @param requiresNewTransactionTemplate {@code REQUIRES_NEW} transaction şablonu
     * @param staleThresholdMinutes          zombi kabul eşiği (dakika, pozitif olmalı)
     */
    StalePendingTicketServiceImpl(
            TicketRepository ticketRepository,
            OutboxEventRepository outboxEventRepository,
            ObjectMapper objectMapper,
            TransactionTemplate requiresNewTransactionTemplate,
            long staleThresholdMinutes) {
        if (staleThresholdMinutes <= 0) {
            throw new IllegalArgumentException("staleThresholdMinutes must be positive");
        }
        this.ticketRepository = ticketRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.requiresNewTransactionTemplate = requiresNewTransactionTemplate;
        this.staleThresholdMinutes = staleThresholdMinutes;
    }

    /**
     * Paylaşımlı Spring {@link TransactionTemplate} bean'ini değiştirmeden, bu servise özel
     * {@code PROPAGATION_REQUIRES_NEW} davranışlı izole bir {@link TransactionTemplate} üretir.
     */
    private static TransactionTemplate createRequiresNewTransactionTemplate(
            PlatformTransactionManager transactionManager) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template;
    }

    /**
     * Zaman aşımı eşiğini ({@code now - staleThresholdMinutes}) geçmiş tüm {@link TicketStatus#PENDING}
     * biletleri {@value #BATCH_SIZE} kayıtlık Keyset Pagination batch'leri halinde tarar ve
     * her kaydı izole kısa bir transaction içinde {@link TicketStatus#CANCELLED} statüsüne çeker.
     *
     * <p><b>İş Akışı ve Sınır Durumları:</b>
     * <ol>
     *   <li>İlk batch {@link TicketRepository#findStalePendingTicketsFirstBatch} ile çekilir.</li>
     *   <li>Batch boş değilse her bilet {@link #cancelSingleStaleTicketSafely(Ticket)} ile izole
     *       biçimde işlenir; tek bir kayıtta hata oluşsa dahi döngü kesilmez.</li>
     *   <li>Dönen batch boyutu {@value #BATCH_SIZE} altındaysa taranacak başka kayıt kalmamıştır
     *       ve döngü sonlandırılır.</li>
     *   <li>Aksi halde batch'in son kaydının {@code id} değeri imleç ({@code lastId}) olarak alınır
     *       ve {@link TicketRepository#findStalePendingTicketsAfterId} ile sonraki batch çekilir.</li>
     * </ol>
     *
     * @return başarıyla {@link TicketStatus#CANCELLED} statüsüne çekilen zombi bilet sayısı
     */
    @Override
    public int cleanupStalePendingTickets() {
        // BaseEntity.createdAt LocalDateTime tipinde olduğundan Hibernate 6 uyumu için LocalDateTime cutoff hesaplanır.
        LocalDateTime cutoff = LocalDateTime.now().minus(Duration.ofMinutes(staleThresholdMinutes));
        Limit batchLimit = Limit.of(BATCH_SIZE);

        int totalCancelled = 0;
        List<Ticket> batch = ticketRepository.findStalePendingTicketsFirstBatch(
                TicketStatus.PENDING,
                cutoff,
                batchLimit
        );

        while (!batch.isEmpty()) {
            for (Ticket candidateTicket : batch) {
                if (cancelSingleStaleTicketSafely(candidateTicket)) {
                    totalCancelled++;
                }
            }

            // Dönen kayıt sayısı batch limitinden azsa taranacak başka zombi kayıt kalmamıştır.
            if (batch.size() < BATCH_SIZE) {
                break;
            }

            UUID lastId = batch.get(batch.size() - 1).getId();
            if (lastId == null) {
                log.error("StalePendingTicketServiceImpl encountered null ticket id at end of batch; aborting pagination to prevent infinite loop.");
                break;
            }

            batch = ticketRepository.findStalePendingTicketsAfterId(
                    TicketStatus.PENDING,
                    cutoff,
                    lastId,
                    batchLimit
            );
        }

        return totalCancelled;
    }

    /**
     * Tek bir zombi {@code PENDING} bileti izole {@code PROPAGATION_REQUIRES_NEW} transaction'ı
     * içinde iptal eder ve aynı transaction'da {@link OutboxEventType#PAYMENT_COMPENSATION_FAILED}
     * mutabakat alarmını kaydeder.
     *
     * <p><b>Poison-Pill Koruması:</b> Bu kayıt sırasında oluşan herhangi bir çalışma zamanı
     * veya serileştirme hatası yakalanıp loglanır ve {@code false} dönülür; böylece batch'teki
     * diğer kayıtların işlenmesi ve Keyset imlecinin ilerlemesi bloklanmaz.
     *
     * @param candidateTicket Keyset batch'inden gelen aday zombi bilet
     * @return bilet bu çağrıda {@code CANCELLED} statüsüne çekildiyse {@code true},
     *         eşzamanlı olarak zaten değiştiyse veya hata oluştuysa {@code false}
     */
    private boolean cancelSingleStaleTicketSafely(Ticket candidateTicket) {
        UUID ticketId = candidateTicket != null ? candidateTicket.getId() : null;
        if (ticketId == null) {
            log.error("StalePendingTicketServiceImpl skipped candidate ticket with null id.");
            return false;
        }

        try {
            Boolean cancelled = requiresNewTransactionTemplate.execute(status -> {
                Optional<Ticket> freshTicketOpt = ticketRepository.findById(ticketId);
                if (freshTicketOpt.isEmpty()) {
                    log.debug("StalePendingTicketServiceImpl skipped ticket [{}]: record no longer exists.", ticketId);
                    return Boolean.FALSE;
                }

                Ticket ticket = freshTicketOpt.get();
                // Eşzamanlı Faz 3a koruması: Bilet bu arada COMPLETED/CANCELLED olduysa dokunma.
                if (ticket.getStatus() != TicketStatus.PENDING) {
                    log.debug("StalePendingTicketServiceImpl skipped ticket [{}]: status already transitioned to [{}].",
                            ticketId, ticket.getStatus());
                    return Boolean.FALSE;
                }

                ticket.setStatus(TicketStatus.CANCELLED);
                ticketRepository.save(ticket);

                // Hayalet çekim görünürlüğü: Bilet iptali ile aynı kısa transaction içinde Outbox alarmı yazılır;
                // JSON serileştirme veya DB yazımı başarısız olursa bilet iptali de atomik olarak geri alınır.
                OutboxEvent compensationAlertEvent = buildGhostChargeOutboxEvent(ticket);
                outboxEventRepository.save(compensationAlertEvent);

                log.error(
                        "CRITICAL: Stale PENDING ticket cancelled after {}m timeout — possible ghost charge! "
                                + "ticketId (conversationId)={}, seatId={}, userId={}, createdAt={}",
                        staleThresholdMinutes,
                        ticket.getId(),
                        ticket.getSeatId(),
                        ticket.getUserId(),
                        ticket.getCreatedAt()
                );
                return Boolean.TRUE;
            });

            return Boolean.TRUE.equals(cancelled);
        } catch (Exception ex) {
            log.error("Failed to cancel stale PENDING ticket [id={}]; isolating error to continue batch cleanup: {}",
                    ticketId, ex.getMessage(), ex);
            return false;
        }
    }

    /**
     * Zaman aşımına uğrayan zombi bilet için finans/operasyon manuel mutabakatını tetikleyecek
     * {@link OutboxEventType#PAYMENT_COMPENSATION_FAILED} outbox olayını oluşturur.
     *
     * @param ticket {@code CANCELLED} statüsüne çekilen zombi bilet
     * @return veritabanına kaydedilmeye hazır {@link OutboxEvent} varlığı
     * @throws IllegalStateException JSON serileştirmesi başarısız olursa (transaction rollback tetikler)
     */
    private OutboxEvent buildGhostChargeOutboxEvent(Ticket ticket) {
        String reason = "Stale PENDING ticket expired after " + staleThresholdMinutes
                + "m; manual reconciliation required for conversationId=" + ticket.getId();

        PaymentCompensationFailedEventPayload payload = new PaymentCompensationFailedEventPayload(
                ticket.getId(),
                ticket.getSeatId(),
                ticket.getUserId(),
                null,
                reason
        );

        String payloadJson;
        try {
            payloadJson = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(
                    "Failed to serialize PaymentCompensationFailedEventPayload for stale ticket " + ticket.getId(), ex);
        }

        return OutboxEvent.builder()
                .aggregateType(PAYMENT_AGGREGATE_TYPE)
                .aggregateId(ticket.getId())
                .eventType(OutboxEventType.PAYMENT_COMPENSATION_FAILED)
                .payloadJson(payloadJson)
                .status(OutboxStatus.PENDING)
                .build();
    }
}
