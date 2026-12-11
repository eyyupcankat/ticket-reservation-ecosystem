package com.eyyupcankat.ticketreservation.ticket.repository;

import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * {@link Ticket} varlığı için kurumsal Spring Data JPA Repository arayüzü.
 *
 * <p>Standart bilet sorgulamalarının yanı sıra Aşama 6.5a zombi {@code PENDING} bilet temizleyicisi
 * için Keyset Pagination (Seek Method) tabanlı batch sorgularını barındırır.
 */
@Repository
public interface TicketRepository extends JpaRepository<Ticket, UUID>, JpaSpecificationExecutor<Ticket> {

    List<Ticket> findByUserId(UUID userId);

    Page<Ticket> findByUserId(UUID userId, Pageable pageable);

    List<Ticket> findByEventId(UUID eventId);

    Page<Ticket> findByEventId(UUID eventId, Pageable pageable);

    Page<Ticket> findByUserIdAndEventId(UUID userId, UUID eventId, Pageable pageable);

    boolean existsByUserIdAndEventId(UUID userId, UUID eventId);

    Optional<Ticket> findBySeatId(UUID seatId);

    Optional<Ticket> findByQrCodeHash(String qrCodeHash);

    List<Ticket> findByStatus(TicketStatus status);

    Page<Ticket> findByEventIdAndStatus(UUID eventId, TicketStatus status, Pageable pageable);

    boolean existsBySeatId(UUID seatId);

    /**
     * Belirtilen statüde kalmış ve eşik zamanından ({@code cutoff}) önce oluşturulmuş bayat (stale)
     * biletlerin ilk batch'ini {@code id} artan sırasında getirir (Keyset Pagination - İlk Sayfa).
     *
     * <p><b>Neden OFFSET yerine Keyset Pagination?</b>
     * Zombi temizleyici her işlediği kaydın statüsünü {@code PENDING -> CANCELLED} olarak değiştirdiği
     * için klasik {@code OFFSET} sayfalama kayıt atlamasına (row skipping) yol açar. {@code ORDER BY t.id ASC}
     * ve {@link Limit} kullanımı hem O(1) indeks taraması hem de deterministik batch ilerlemesi sağlar.
     *
     * <p><b>Zaman Tipi Notu:</b> {@code BaseEntity.createdAt} alanı {@link LocalDateTime} tipinde olduğu için
     * Hibernate 6 tip uyumluluğu gereği {@code cutoff} parametresi {@link LocalDateTime} olarak alınır.
     *
     * @param status taranacak bilet statüsü (tipik olarak {@link TicketStatus#PENDING})
     * @param cutoff bu zaman damgasından önce oluşturulmuş kayıtlar bayat kabul edilir
     * @param limit  tek batch'te çekilecek maksimum kayıt sayısı (örn. {@code Limit.of(200)})
     * @return {@code id} artan sırasında ilk bayat bilet batch'i
     */
    // BaseEntity.createdAt LocalDateTime olduğu için JPQL tip uyumu adına cutoff LocalDateTime seçilmiştir.
    @Query("SELECT t FROM Ticket t WHERE t.status = :status AND t.createdAt < :cutoff ORDER BY t.id ASC")
    List<Ticket> findStalePendingTicketsFirstBatch(
            @Param("status") TicketStatus status,
            @Param("cutoff") LocalDateTime cutoff,
            Limit limit
    );

    /**
     * Keyset Pagination ile bir önceki batch'in son {@code id} değerinden ({@code lastId}) sonraki
     * bayat (stale) bilet batch'ini getirir.
     *
     * <p><b>Zehirli Kayıt (Poison-Pill) Koruması:</b>
     * Önceki batch'te bir kayıt hata nedeniyle {@code PENDING} statüsünde kalsa bile {@code t.id > :lastId}
     * koşulu sayesinde sonraki batch aynı kayda takılıp sonsuz döngüye girmeden ilerler.
     *
     * @param status taranacak bilet statüsü (tipik olarak {@link TicketStatus#PENDING})
     * @param cutoff bu zaman damgasından önce oluşturulmuş kayıtlar bayat kabul edilir
     * @param lastId önceki batch'teki son biletin UUID kimliği (keyset cursor)
     * @param limit  tek batch'te çekilecek maksimum kayıt sayısı (örn. {@code Limit.of(200)})
     * @return {@code lastId} değerinden büyük {@code id}'ye sahip sonraki bayat bilet batch'i
     */
    @Query("SELECT t FROM Ticket t WHERE t.status = :status AND t.createdAt < :cutoff AND t.id > :lastId ORDER BY t.id ASC")
    List<Ticket> findStalePendingTicketsAfterId(
            @Param("status") TicketStatus status,
            @Param("cutoff") LocalDateTime cutoff,
            @Param("lastId") UUID lastId,
            Limit limit
    );
}
