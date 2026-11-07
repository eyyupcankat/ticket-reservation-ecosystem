package com.eyyupcankat.ticketreservation.ticket.specification;

import com.eyyupcankat.ticketreservation.ticket.dto.TicketFilterRequestDto;
import com.eyyupcankat.ticketreservation.ticket.entity.Ticket;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link Ticket} entity'si için Spring Data JPA Criteria API tabanlı dinamik arama spesifikasyonu.
 */
public final class TicketSpecification {

    private TicketSpecification() {
    }

    /**
     * DTO kriter nesnesindeki dolu parametrelere göre tek bir birleşik {@link Specification} oluşturur.
     *
     * @param filter bilet filtreleme parametreleri
     * @return Ticket Specification predicate nesnesi
     */
    public static Specification<Ticket> filterBy(TicketFilterRequestDto filter) {
        return (root, query, cb) -> {
            if (filter == null) {
                return cb.conjunction();
            }

            List<Predicate> predicates = new ArrayList<>();

            if (filter.getUserId() != null) {
                predicates.add(cb.equal(root.get("userId"), filter.getUserId()));
            }

            if (filter.getEventId() != null) {
                predicates.add(cb.equal(root.get("eventId"), filter.getEventId()));
            }

            if (filter.getStatus() != null) {
                predicates.add(cb.equal(root.get("status"), filter.getStatus()));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}

