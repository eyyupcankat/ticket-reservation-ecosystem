package com.eyyupcankat.ticketreservation.ticket.scheduler;

import com.eyyupcankat.ticketreservation.common.lock.DistributedLockService;
import com.eyyupcankat.ticketreservation.notification.kafka.dto.PaymentCompensationFailedEventPayload;
import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxEventType;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxStatus;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.eyyupcankat.ticketreservation.ticket.repository.OutboxEventRepository;
import com.eyyupcankat.ticketreservation.ticket.repository.TicketRepository;
import com.eyyupcankat.ticketreservation.ticket.service.StalePendingTicketService;
import com.eyyupcankat.ticketreservation.ticket.service.StalePendingTicketServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.client.RedisException;
import org.springframework.data.domain.Limit;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Zombi {@code PENDING} bilet temizleyicisi ({@link StalePendingTicketServiceImpl}) ve
 * dağıtık lider kilitli zamanlayıcı ({@link StalePendingTicketScheduler}) için TDD birim testleri.
 *
 * <p><b>Doğrulanan Kritik Senaryolar:</b>
 * <ul>
 *   <li>Keyset Pagination (Seek Method): 200 kayıtlık ilk batch sonrası {@code lastId} imleciyle
 *       ikinci batch'e geçilmesi ve {@code < 200} kayıt döndüğünde döngünün sonlanması.</li>
 *   <li>Hayalet Çekim Görünürlüğü (Ghost Charge Visibility): 15 dakikayı aşan {@code PENDING}
 *       biletin {@code CANCELLED} yapılmasıyla aynı kısa {@code REQUIRES_NEW} transaction'ı içinde
 *       {@code PAYMENT_COMPENSATION_FAILED} Outbox kaydının yazılması.</li>
 *   <li>Eşzamanlı Faz 3a Koruması: Batch sorgusu ile izole transaction arasında {@code COMPLETED}
 *       statüsüne geçen biletin atlanması.</li>
 *   <li>Poison-Pill İzolasyonu: Tek bir kayıtta oluşan hatanın batch'in geri kalanını durdurmaması.</li>
 *   <li>Lider Kilitli Zamanlayıcı: Kilit edinme, {@code finally} bloğunda güvenli kilit bırakma,
 *       kilit alınamadığında atlama ve {@link RedisException} dayanıklılığı.</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("StalePendingTicketService & StalePendingTicketScheduler Unit Tests")
class StalePendingTicketSchedulerTest {

    private static final String EXPECTED_LOCK_KEY = "lock:scheduler:stale-pending-tickets";
    private static final long EXPECTED_WAIT_TIME_MS = 0L;
    private static final long EXPECTED_LEASE_TIME_MS = 60_000L;

    // ─── StalePendingTicketServiceImpl Tests ────────────────────────────────────

    @Nested
    @DisplayName("StalePendingTicketServiceImpl (Keyset Pagination, Race Guard & Poison-Pill Isolation)")
    class ServiceTests {

        @Mock
        private TicketRepository ticketRepository;

        @Mock
        private OutboxEventRepository outboxEventRepository;

        @Mock
        private PlatformTransactionManager transactionManager;

        private ObjectMapper objectMapper;
        private StalePendingTicketServiceImpl stalePendingTicketService;

        @BeforeEach
        void setUpService() {
            objectMapper = new ObjectMapper().findAndRegisterModules();
            stalePendingTicketService = new StalePendingTicketServiceImpl(
                    ticketRepository,
                    outboxEventRepository,
                    objectMapper,
                    transactionManager,
                    15L
            );
        }

        @Test
        @DisplayName("Keyset Pagination: İlk batch 200 kayıt döndüğünde lastId ile ikinci batch çağrılır ve < 200 olunca durur")
        void cleanupStalePendingTickets_WhenMultipleBatchesExist_ShouldPaginateWithKeysetAndStopBelowBatchSize() {
            // GIVEN: İlk batch tam 200 bilet, ikinci batch 3 bilet
            List<Ticket> firstBatch = new ArrayList<>(200);
            for (int i = 0; i < 200; i++) {
                Ticket t = buildPendingTicket(UUID.randomUUID());
                firstBatch.add(t);
            }
            UUID lastIdOfFirstBatch = firstBatch.get(199).getId();

            List<Ticket> secondBatch = List.of(
                    buildPendingTicket(UUID.randomUUID()),
                    buildPendingTicket(UUID.randomUUID()),
                    buildPendingTicket(UUID.randomUUID())
            );

            given(transactionManager.getTransaction(any(TransactionDefinition.class)))
                    .willAnswer(inv -> new SimpleTransactionStatus());
            given(ticketRepository.findStalePendingTicketsFirstBatch(
                    eq(TicketStatus.PENDING), any(LocalDateTime.class), eq(Limit.of(200))))
                    .willReturn(firstBatch);
            given(ticketRepository.findStalePendingTicketsAfterId(
                    eq(TicketStatus.PENDING), any(LocalDateTime.class), eq(lastIdOfFirstBatch), eq(Limit.of(200))))
                    .willReturn(secondBatch);

            // Tüm 203 bilet için findById taze PENDING kaydını döner
            List<Ticket> allTickets = new ArrayList<>(203);
            allTickets.addAll(firstBatch);
            allTickets.addAll(secondBatch);
            for (Ticket t : allTickets) {
                given(ticketRepository.findById(t.getId())).willReturn(Optional.of(t));
            }

            // WHEN
            int cancelledCount = stalePendingTicketService.cleanupStalePendingTickets();

            // THEN
            assertThat(cancelledCount).isEqualTo(203);
            verify(ticketRepository, times(1)).findStalePendingTicketsFirstBatch(
                    eq(TicketStatus.PENDING), any(LocalDateTime.class), eq(Limit.of(200)));
            verify(ticketRepository, times(1)).findStalePendingTicketsAfterId(
                    eq(TicketStatus.PENDING), any(LocalDateTime.class), eq(lastIdOfFirstBatch), eq(Limit.of(200)));
            verify(outboxEventRepository, times(203)).save(any(OutboxEvent.class));
            verify(transactionManager, times(203)).commit(any(TransactionStatus.class));
        }

        @Test
        @DisplayName("Hayalet Çekim Görünürlüğü: 15dk+ PENDING bilet CANCELLED olur ve aynı kısa TX'te PAYMENT_COMPENSATION_FAILED outbox yazılır")
        void cleanupStalePendingTickets_WhenStalePendingTicketFound_ShouldCancelAndWriteCompensationOutboxInSameTx() throws Exception {
            // GIVEN
            UUID ticketId = UUID.randomUUID();
            Ticket staleTicket = buildPendingTicket(ticketId);

            given(transactionManager.getTransaction(any(TransactionDefinition.class)))
                    .willReturn(new SimpleTransactionStatus());
            given(ticketRepository.findStalePendingTicketsFirstBatch(
                    eq(TicketStatus.PENDING), any(LocalDateTime.class), eq(Limit.of(200))))
                    .willReturn(List.of(staleTicket));
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(staleTicket));

            // WHEN
            int cancelledCount = stalePendingTicketService.cleanupStalePendingTickets();

            // THEN
            assertThat(cancelledCount).isEqualTo(1);
            assertThat(staleTicket.getStatus()).isEqualTo(TicketStatus.CANCELLED);
            verify(ticketRepository).save(staleTicket);

            ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
            verify(outboxEventRepository).save(outboxCaptor.capture());
            OutboxEvent savedOutbox = outboxCaptor.getValue();

            assertThat(savedOutbox.getAggregateType()).isEqualTo("PAYMENT");
            assertThat(savedOutbox.getAggregateId()).isEqualTo(ticketId);
            assertThat(savedOutbox.getEventType()).isEqualTo(OutboxEventType.PAYMENT_COMPENSATION_FAILED);
            assertThat(savedOutbox.getStatus()).isEqualTo(OutboxStatus.PENDING);

            PaymentCompensationFailedEventPayload payload = objectMapper.readValue(
                    savedOutbox.getPayloadJson(), PaymentCompensationFailedEventPayload.class);
            assertThat(payload.ticketId()).isEqualTo(ticketId);
            assertThat(payload.seatId()).isEqualTo(staleTicket.getSeatId());
            assertThat(payload.userId()).isEqualTo(staleTicket.getUserId());
            assertThat(payload.paymentTransId()).isNull();
            assertThat(payload.reason()).contains(ticketId.toString());

            verify(transactionManager, times(1)).commit(any(TransactionStatus.class));
        }

        @Test
        @DisplayName("Eşzamanlı Faz 3a Koruması (Race Guard): Bilet bu arada COMPLETED olduysa iptal edilmez ve outbox yazılmaz")
        void cleanupStalePendingTickets_WhenTicketConcurrentlyCompleted_ShouldSkipWithoutModifying() {
            // GIVEN: Batch sorgusunda PENDING görünmüş, ancak taze findById'de COMPLETED olmuş
            UUID ticketId = UUID.randomUUID();
            Ticket candidateFromBatch = buildPendingTicket(ticketId);
            Ticket freshCompletedTicket = buildPendingTicket(ticketId);
            freshCompletedTicket.setStatus(TicketStatus.COMPLETED);

            given(transactionManager.getTransaction(any(TransactionDefinition.class)))
                    .willReturn(new SimpleTransactionStatus());
            given(ticketRepository.findStalePendingTicketsFirstBatch(
                    eq(TicketStatus.PENDING), any(LocalDateTime.class), eq(Limit.of(200))))
                    .willReturn(List.of(candidateFromBatch));
            given(ticketRepository.findById(ticketId)).willReturn(Optional.of(freshCompletedTicket));

            // WHEN
            int cancelledCount = stalePendingTicketService.cleanupStalePendingTickets();

            // THEN
            assertThat(cancelledCount).isZero();
            assertThat(freshCompletedTicket.getStatus()).isEqualTo(TicketStatus.COMPLETED);
            verify(ticketRepository, never()).save(any());
            verify(outboxEventRepository, never()).save(any());
        }

        @Test
        @DisplayName("Poison-Pill İzolasyonu: Tek bir bilette DB hatası oluşsa bile batch'teki diğer biletler güvenle temizlenir")
        void cleanupStalePendingTickets_WhenSingleTicketFails_ShouldIsolateErrorAndProcessRemainingTickets() {
            // GIVEN: 3 bilet; 2. bilette DB hatası oluşur
            Ticket first = buildPendingTicket(UUID.randomUUID());
            Ticket poisonPill = buildPendingTicket(UUID.randomUUID());
            Ticket third = buildPendingTicket(UUID.randomUUID());

            given(transactionManager.getTransaction(any(TransactionDefinition.class)))
                    .willAnswer(inv -> new SimpleTransactionStatus());
            given(ticketRepository.findStalePendingTicketsFirstBatch(
                    eq(TicketStatus.PENDING), any(LocalDateTime.class), eq(Limit.of(200))))
                    .willReturn(List.of(first, poisonPill, third));

            given(ticketRepository.findById(first.getId())).willReturn(Optional.of(first));
            given(ticketRepository.findById(poisonPill.getId())).willReturn(Optional.of(poisonPill));
            given(ticketRepository.findById(third.getId())).willReturn(Optional.of(third));

            given(ticketRepository.save(first)).willReturn(first);
            given(ticketRepository.save(poisonPill)).willThrow(new RuntimeException("Simulated poison-pill DB error"));
            given(ticketRepository.save(third)).willReturn(third);

            // WHEN
            int cancelledCount = stalePendingTicketService.cleanupStalePendingTickets();

            // THEN
            assertThat(cancelledCount).isEqualTo(2);
            assertThat(first.getStatus()).isEqualTo(TicketStatus.CANCELLED);
            assertThat(third.getStatus()).isEqualTo(TicketStatus.CANCELLED);
            verify(outboxEventRepository, times(2)).save(any(OutboxEvent.class));
            verify(transactionManager, times(2)).commit(any(TransactionStatus.class));
            verify(transactionManager, times(1)).rollback(any(TransactionStatus.class));
        }

        private Ticket buildPendingTicket(UUID id) {
            Ticket ticket = Ticket.builder()
                    .userId(UUID.randomUUID())
                    .seatId(UUID.randomUUID())
                    .eventId(UUID.randomUUID())
                    .purchasePrice(new BigDecimal("150.00"))
                    .status(TicketStatus.PENDING)
                    .build();
            ticket.setId(id);
            ticket.setCreatedAt(LocalDateTime.now().minusMinutes(25));
            return ticket;
        }
    }

    // ─── StalePendingTicketScheduler Tests ──────────────────────────────────────

    @Nested
    @DisplayName("StalePendingTicketScheduler (Leader Lock & Redis Resilience)")
    class SchedulerTests {

        @Mock
        private StalePendingTicketService stalePendingTicketService;

        @Mock
        private DistributedLockService distributedLockService;

        private StalePendingTicketScheduler scheduler;

        @BeforeEach
        void setUpScheduler() {
            scheduler = new StalePendingTicketScheduler(stalePendingTicketService, distributedLockService);
        }

        @Test
        @DisplayName("Lider kilidi alındığında temizlik servisi çalışır ve kilit finally bloğunda serbest bırakılır")
        void cleanupStalePendingTickets_WhenLockAcquired_ShouldRunCleanupAndUnlock() {
            // GIVEN
            given(distributedLockService.tryLock(EXPECTED_LOCK_KEY, EXPECTED_WAIT_TIME_MS, EXPECTED_LEASE_TIME_MS))
                    .willReturn(true);
            given(stalePendingTicketService.cleanupStalePendingTickets()).willReturn(4);

            // WHEN
            scheduler.cleanupStalePendingTickets();

            // THEN
            verify(stalePendingTicketService).cleanupStalePendingTickets();
            verify(distributedLockService).unlock(EXPECTED_LOCK_KEY);
        }

        @Test
        @DisplayName("Lider kilidi alındıktan sonra servis hata fırlatsa bile kilit finally bloğunda serbest bırakılır")
        void cleanupStalePendingTickets_WhenServiceThrows_ShouldStillUnlockInFinally() {
            // GIVEN
            given(distributedLockService.tryLock(EXPECTED_LOCK_KEY, EXPECTED_WAIT_TIME_MS, EXPECTED_LEASE_TIME_MS))
                    .willReturn(true);
            given(stalePendingTicketService.cleanupStalePendingTickets())
                    .willThrow(new RuntimeException("Unexpected DB failure"));

            // WHEN + THEN
            assertThatThrownBy(() -> scheduler.cleanupStalePendingTickets())
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("Unexpected DB failure");

            verify(distributedLockService).unlock(EXPECTED_LOCK_KEY);
        }

        @Test
        @DisplayName("Lider kilidi alınamadığında temizlik servisi ve unlock çağrılmaz")
        void cleanupStalePendingTickets_WhenLockNotAcquired_ShouldSkipCleanupAndNotUnlock() {
            // GIVEN
            given(distributedLockService.tryLock(EXPECTED_LOCK_KEY, EXPECTED_WAIT_TIME_MS, EXPECTED_LEASE_TIME_MS))
                    .willReturn(false);

            // WHEN
            scheduler.cleanupStalePendingTickets();

            // THEN
            verify(stalePendingTicketService, never()).cleanupStalePendingTickets();
            verify(distributedLockService, never()).unlock(any());
        }

        @Test
        @DisplayName("Redis erişilemez olduğunda RedisException temiz biçimde yakalanır ve scheduler çökmez")
        void cleanupStalePendingTickets_WhenRedisExceptionOccurs_ShouldHandleCleanlyWithoutUnlock() {
            // GIVEN
            given(distributedLockService.tryLock(EXPECTED_LOCK_KEY, EXPECTED_WAIT_TIME_MS, EXPECTED_LEASE_TIME_MS))
                    .willThrow(new RedisException("Redis cluster unreachable"));

            // WHEN + THEN
            assertThatCode(() -> scheduler.cleanupStalePendingTickets())
                    .doesNotThrowAnyException();

            verify(stalePendingTicketService, never()).cleanupStalePendingTickets();
            verify(distributedLockService, never()).unlock(any());
        }
    }
}
