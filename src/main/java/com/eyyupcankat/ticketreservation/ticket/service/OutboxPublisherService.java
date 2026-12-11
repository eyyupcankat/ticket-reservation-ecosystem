package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.common.lock.DistributedLockService;
import com.eyyupcankat.ticketreservation.notification.kafka.KafkaEventProducerService;
import com.eyyupcankat.ticketreservation.ticket.entity.OutboxEvent;
import com.eyyupcankat.ticketreservation.ticket.enums.OutboxStatus;
import com.eyyupcankat.ticketreservation.ticket.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.client.RedisException;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;

/**
 * Transactional Outbox tablosunda bekleyen ({@link OutboxStatus#PENDING}) domain olaylarını
 * periyodik olarak tarayıp Apache Kafka'ya güvenli biçimde yayınlayan dağıtık lider kilitli poller servisidir.
 *
 * <p><b>Mimarideki Rolü (Transactional Outbox Pattern - Polling Publisher):</b>
 * <ul>
 *   <li><b>Dual-Write Güvenliği:</b> İş servisleri (ör. bilet satın alma, iade, OTP) kendi PostgreSQL
 *       transaction'ları içinde {@link OutboxEvent} kaydı yazar. Bu servis ise commit edilmiş kayıtları
 *       asenkron olarak Kafka'ya aktararak veritabanı ile mesaj kuyruğu arasında nihai tutarlılık
 *       (Eventual Consistency) sağlar.</li>
 *   <li><b>Dağıtık Lider Kilidi (Leader Election):</b> Çoklu pod/instance ortamında aynı outbox kayıtlarının
 *       eşzamanlı taranıp mükerrer (duplicate) yayınlanmasını engellemek için {@link DistributedLockService}
 *       üzerinden {@code waitTime=0} ile non-blocking lider kilidi alınır.</li>
 *   <li><b>Zero Transaction Starvation (Sıfır Bağlantı Havuzu Darboğazı):</b> {@link #publishPendingEvents()}
 *       metodu kesinlikle {@code @Transactional} ile işaretlenmez. Kafka ağ I/O çağrısı herhangi bir veritabanı
 *       transaction'ı dışında yürütülür; veritabanı güncellemesi yalnızca her bir kayıt için kısa ömürlü
 *       programatik {@link TransactionTemplate} bloğunda yapılır.</li>
 *   <li><b>Kayıt Bazlı İzolasyon (Per-Record Isolation) ve Exponential Backoff:</b> Bir kaydın Kafka'ya
 *       gönderiminde hata oluşması önceki kayıtların {@code SENT} durumunu geri almaz ve sonraki kayıtların
 *       işlenmesini durdurmaz. Başarısız kayıtlar üstel geri çekilme (exponential backoff) ile yeniden
 *       denenmek üzere zamanlanır; {@link #MAX_RETRIES} sınırına ulaşan kayıtlar {@link OutboxStatus#FAILED}
 *       durumuna çekilir.</li>
 *   <li><b>Hassas Veri Maskeleme (Sensitive Payload Redaction):</b> {@code isSensitivePayload() == true} olan
 *       olayların (ör. {@code AUTH_OTP_REQUESTED}) ham JSON yükü, Kafka'ya başarıyla teslim edildikten hemen
 *       sonra veritabanında {@value #REDACTED_PAYLOAD} ile maskelenir.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutboxPublisherService {

    static final String LOCK_KEY = "lock:scheduler:outbox-publisher";

    // waitTime=0: Kilidi başka bir pod zaten aldıysa beklemek yerine bu turu anında atla (non-blocking leader election).
    static final long WAIT_TIME_MS = 0L;

    // leaseTime=30s: Bir batch'in Kafka'ya gönderimi sırasında pod aniden çökerse kilidin sonsuza dek
    // asılı kalmasını (deadlock) önleyen güvenli kiralama süresi.
    static final long LEASE_TIME_MS = 30_000L;

    static final int BATCH_SIZE = 100;
    static final int MAX_RETRIES = 5;
    static final String REDACTED_PAYLOAD = "[REDACTED]";

    // last_error sütununun devasa hata metinleriyle şişmesini engellemek için güvenli karakter üst sınırı.
    private static final int MAX_ERROR_LENGTH = 2000;

    // Üstel geri çekilme (Exponential Backoff) takvimi (saniye cinsinden):
    // 1. hata -> 5sn, 2. hata -> 15sn, 3. hata -> 45sn, 4. hata -> 120sn, 5+ -> 300sn (üst sınır).
    private static final long[] BACKOFF_SECONDS = {5L, 15L, 45L, 120L, 300L};

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaEventProducerService kafkaEventProducerService;
    private final DistributedLockService distributedLockService;
    private final TransactionTemplate transactionTemplate;

    /**
     * Önceki çalışma tamamlandıktan 3 saniye sonra ({@code fixedDelay = 3000}) tetiklenerek
     * yayına hazır {@link OutboxStatus#PENDING} olayları Kafka'ya aktarır.
     *
     * <p><b>İş Akışı:</b>
     * <ol>
     *   <li>{@value #LOCK_KEY} anahtarı için non-blocking lider kilidi denenir; alınamazsa tur atlanır.</li>
     *   <li>Öncelik ({@code priority DESC}) ve oluşturulma zamanı ({@code createdAt ASC}) sırasıyla
     *       en fazla {@value #BATCH_SIZE} adet hazır olay çekilir.</li>
     *   <li>Her olay tek tek ve izole biçimde Kafka'ya gönderilir; başarı/hata durumları kısa
     *       {@link TransactionTemplate} bloklarıyla kalıcılaştırılır.</li>
     *   <li>Redis kesintisinde {@link RedisException} temiz biçimde loglanır; scheduler thread'i çökmez.</li>
     *   <li>Kilit alındıysa {@code finally} bloğunda her koşulda serbest bırakılır.</li>
     * </ol>
     */
    @Scheduled(fixedDelay = 3000)
    public void publishPendingEvents() {
        boolean lockAcquired = false;
        try {
            lockAcquired = distributedLockService.tryLock(LOCK_KEY, WAIT_TIME_MS, LEASE_TIME_MS);
            if (!lockAcquired) {
                log.debug("OutboxPublisherService skipped: another instance holds leader lock [{}]", LOCK_KEY);
                return;
            }

            List<OutboxEvent> events = outboxEventRepository.findReadyPendingEvents(
                    OutboxStatus.PENDING,
                    Instant.now(),
                    PageRequest.of(0, BATCH_SIZE)
            );

            if (events.isEmpty()) {
                log.trace("OutboxPublisherService found no ready PENDING events.");
                return;
            }

            log.debug("OutboxPublisherService fetched [{}] ready PENDING outbox events.", events.size());
            for (OutboxEvent event : events) {
                processSingleEvent(event);
            }
        } catch (RedisException ex) {
            // Redis erişilemez olduğunda scheduler thread'inin gürültülü stack-trace ile kesintiye uğramasını engelle.
            log.error("OutboxPublisherService encountered Redis error while processing leader lock [{}]",
                    LOCK_KEY, ex);
        } finally {
            if (lockAcquired) {
                try {
                    distributedLockService.unlock(LOCK_KEY);
                } catch (Exception ex) {
                    log.error("OutboxPublisherService failed to release leader lock [{}]", LOCK_KEY, ex);
                }
            }
        }
    }

    /**
     * Tek bir outbox olayını izole biçimde Kafka'ya yayınlar ve sonucuna göre durum geçişini
     * kısa ömürlü bir veritabanı transaction'ında kaydeder.
     *
     * <p><b>Önemli Tasarım Kararı:</b>
     * Kafka broker'a ağ çağrısı ({@code publish}) herhangi bir veritabanı transaction'ı açılmadan önce yapılır.
     * Hata durumunda yalnızca bu olay için yeniden deneme veya {@code FAILED} geçişi kaydedilir;
     * batch içindeki diğer olaylar etkilenmez.
     *
     * @param event Kafka'ya yayınlanacak bekleyen outbox olayı.
     */
    private void processSingleEvent(OutboxEvent event) {
        try {
            // Kafka I/O strictly OUTSIDE any DB transaction (Zero Transaction Starvation).
            kafkaEventProducerService.publish(event);
        } catch (Exception ex) {
            log.error("Failed to publish outbox event [id={}, type={}, retryCount={}]: {}",
                    event.getId(), event.getEventType(), event.getRetryCount(), ex.getMessage(), ex);
            handlePublishFailure(event, ex);
            return;
        }

        markAsSent(event);
    }

    /**
     * Kafka'ya başarıyla teslim edilen olayı kısa bir transaction içinde {@link OutboxStatus#SENT}
     * durumuna çeker; hassas veri içeren olayların ham JSON yükünü {@value #REDACTED_PAYLOAD} ile maskeler.
     *
     * @param event Kafka'ya başarıyla gönderilmiş outbox olayı.
     */
    private void markAsSent(OutboxEvent event) {
        try {
            transactionTemplate.executeWithoutResult(status -> {
                event.setStatus(OutboxStatus.SENT);
                event.setProcessedAt(Instant.now());
                event.setNextRetryAt(null);
                event.setLastError(null);

                // Hassas olayların (örn. OTP) ham payload'ı Kafka'ya aktarıldıktan sonra DB'de bırakılmaz.
                if (event.getEventType() != null && event.getEventType().isSensitivePayload()) {
                    event.setPayloadJson(REDACTED_PAYLOAD);
                }

                outboxEventRepository.save(event);
            });
        } catch (Exception dbEx) {
            // İzolasyon: DB güncellemesi başarısız olursa yalnızca bu kayıt PENDING kalır (idempotent yeniden deneme);
            // batch'teki sonraki kayıtların işlenmesi engellenmez.
            log.error("Published outbox event [id={}] to Kafka but failed to persist SENT status: {}",
                    event.getId(), dbEx.getMessage(), dbEx);
        }
    }

    /**
     * Kafka yayını başarısız olan olayın {@code retryCount} sayacını artırır, hata mesajını kaydeder
     * ve yeniden deneme sınırına göre {@link OutboxStatus#PENDING} (exponential backoff ile) veya
     * {@link OutboxStatus#FAILED} durumuna geçişini kısa bir transaction içinde kalıcılaştırır.
     *
     * @param event Yayını başarısız olan outbox olayı.
     * @param ex    Yayın sırasında fırlatılan istisna.
     */
    private void handlePublishFailure(OutboxEvent event, Exception ex) {
        try {
            transactionTemplate.executeWithoutResult(status -> {
                int currentRetries = event.getRetryCount() != null ? event.getRetryCount() : 0;
                int newRetryCount = currentRetries + 1;

                event.setRetryCount(newRetryCount);
                event.setLastError(truncateError(ex));

                if (newRetryCount >= MAX_RETRIES) {
                    event.setStatus(OutboxStatus.FAILED);
                    event.setNextRetryAt(null);
                    log.error("Outbox event [id={}, type={}] reached max retries ({}) and transitioned to FAILED.",
                            event.getId(), event.getEventType(), MAX_RETRIES);
                } else {
                    long backoffSeconds = backoffSecondsForAttempt(newRetryCount);
                    event.setStatus(OutboxStatus.PENDING);
                    event.setNextRetryAt(Instant.now().plusSeconds(backoffSeconds));
                    log.warn("Outbox event [id={}, type={}] scheduled for retry {}/{} in {}s.",
                            event.getId(), event.getEventType(), newRetryCount, MAX_RETRIES, backoffSeconds);
                }

                outboxEventRepository.save(event);
            });
        } catch (Exception dbEx) {
            log.error("Failed to persist retry/failure state for outbox event [id={}]: {}",
                    event.getId(), dbEx.getMessage(), dbEx);
        }
    }

    /**
     * Verilen başarısız deneme sayısına (1-tabanlı) karşılık gelen üstel geri çekilme (exponential backoff)
     * bekleme süresini saniye cinsinden hesaplar.
     *
     * @param attempt Yeni deneme sayısı (1 -> 5sn, 2 -> 15sn, 3 -> 45sn, 4 -> 120sn, 5+ -> 300sn).
     * @return Sonraki denemeye kadar beklenecek saniye miktarı.
     */
    private long backoffSecondsForAttempt(int attempt) {
        int index = Math.max(0, Math.min(attempt - 1, BACKOFF_SECONDS.length - 1));
        return BACKOFF_SECONDS[index];
    }

    /**
     * İstisna mesajını veritabanı {@code last_error} sütunu için güvenli uzunluğa kırpar.
     * Mesaj boşsa istisnanın sınıf adını döndürerek tanılama bilgisinin kaybolmamasını sağlar.
     *
     * @param ex Kaydedilecek istisna.
     * @return Kırpılmış ve null olmayan hata özeti.
     */
    private String truncateError(Exception ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            message = ex.getClass().getSimpleName();
        }
        return message.length() > MAX_ERROR_LENGTH
                ? message.substring(0, MAX_ERROR_LENGTH)
                : message;
    }
}
