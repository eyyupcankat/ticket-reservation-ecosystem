package com.eyyupcankat.ticketreservation.event.specification;

import com.eyyupcankat.ticketreservation.event.dto.EventFilterRequestDto;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * {@link Event} entity'si için Spring Data JPA Criteria API tabanlı dinamik arama spesifikasyonu.
 *
 * <p>SQL injection risklerini ortadan kaldırır, tip güvenli predicate üretimi sağlar
 * ve null gelen parametreleri otomatik olarak sorgudan hariç tutar.
 */
public final class EventSpecification {

    private EventSpecification() {
        // Utility class: private constructor
    }

    /**
     * DTO kriter nesnesindeki dolu parametrelere göre tek bir birleşik Specification oluşturur.
     *
     * @param filter filtreleme parametreleri (null gelebilir)
     * @return Event Specification
     */
    public static Specification<Event> filterBy(EventFilterRequestDto filter) {
        return (root, query, cb) -> {
            if (filter == null) {
                return cb.conjunction();
            }

            List<Predicate> predicates = new ArrayList<>();

            // 1. Etkinlik adı filtresi (case-insensitive LIKE %name%)
            if (StringUtils.hasText(filter.getName())) {
                predicates.add(cb.like(
                        cb.lower(root.get("name")),
                        "%" + filter.getName().trim().toLowerCase() + "%"
                ));
            }

            // 2. Mekan adı filtresi (case-insensitive LIKE %venueName%)
            if (StringUtils.hasText(filter.getVenueName())) {
                predicates.add(cb.like(
                        cb.lower(root.get("venueName")),
                        "%" + filter.getVenueName().trim().toLowerCase() + "%"
                ));
            }

            // 3. Tarih aralığı filtresi (esnek: from & to, sadece from, sadece to)
            if (filter.getStartDateFrom() != null && filter.getStartDateTo() != null) {
                predicates.add(cb.between(root.get("date"), filter.getStartDateFrom(), filter.getStartDateTo()));
            } else if (filter.getStartDateFrom() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("date"), filter.getStartDateFrom()));
            } else if (filter.getStartDateTo() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("date"), filter.getStartDateTo()));
            }

            // 4. Etkinlik statüsü filtresi (Spesifik verilmemişse ve includeCancelled false ise CANCELLED hariç tutulur)
            if (filter.getStatus() != null) {
                predicates.add(cb.equal(root.get("status"), filter.getStatus()));
            } else if (!Boolean.TRUE.equals(filter.getIncludeCancelled())) {
                predicates.add(cb.notEqual(root.get("status"), EventStatus.CANCELLED));
            }

            // 5. Organizatör kullanıcı ID filtresi
            if (filter.getUserId() != null) {
                predicates.add(cb.equal(root.get("userId"), filter.getUserId()));
            }

            // 6. Onay durumu filtresi
            if (filter.getIsVerified() != null) {
                predicates.add(cb.equal(root.get("isVerified"), filter.getIsVerified()));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    /**
     * Tekil isim filtresi oluşturur.
     */
    public static Specification<Event> withName(String name) {
        return (root, query, cb) -> StringUtils.hasText(name)
                ? cb.like(cb.lower(root.get("name")), "%" + name.trim().toLowerCase() + "%")
                : cb.conjunction();
    }

    /**
     * Tekil mekan adı filtresi oluşturur.
     */
    public static Specification<Event> withVenueName(String venueName) {
        return (root, query, cb) -> StringUtils.hasText(venueName)
                ? cb.like(cb.lower(root.get("venueName")), "%" + venueName.trim().toLowerCase() + "%")
                : cb.conjunction();
    }

    /**
     * Tekil tarih aralığı filtresi oluşturur.
     */
    public static Specification<Event> withDateRange(LocalDateTime from, LocalDateTime to) {
        return (root, query, cb) -> {
            if (from != null && to != null) {
                return cb.between(root.get("date"), from, to);
            } else if (from != null) {
                return cb.greaterThanOrEqualTo(root.get("date"), from);
            } else if (to != null) {
                return cb.lessThanOrEqualTo(root.get("date"), to);
            }
            return cb.conjunction();
        };
    }

    /**
     * Tekil statü filtresi oluşturur.
     */
    public static Specification<Event> withStatus(EventStatus status) {
        return (root, query, cb) -> status != null
                ? cb.equal(root.get("status"), status)
                : cb.conjunction();
    }

    /**
     * Tekil organizatör kullanıcı ID filtresi oluşturur.
     */
    public static Specification<Event> withUserId(UUID userId) {
        return (root, query, cb) -> userId != null
                ? cb.equal(root.get("userId"), userId)
                : cb.conjunction();
    }

    /**
     * Tekil onay durumu filtresi oluşturur.
     */
    public static Specification<Event> withVerified(Boolean isVerified) {
        return (root, query, cb) -> isVerified != null
                ? cb.equal(root.get("isVerified"), isVerified)
                : cb.conjunction();
    }
}

