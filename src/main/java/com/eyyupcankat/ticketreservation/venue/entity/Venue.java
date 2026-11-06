package com.eyyupcankat.ticketreservation.venue.entity;

import com.eyyupcankat.ticketreservation.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

/**
 * Represents a fixed event venue (e.g. Zorlu PSM, stadium, concert hall).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "venues")
@SQLDelete(sql = "UPDATE venues SET is_deleted = true WHERE id = ?")
@SQLRestriction("is_deleted = false")
public class Venue extends BaseEntity {

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "city", nullable = false)
    private String city;

    @Column(name = "address", nullable = false, columnDefinition = "TEXT")
    private String address;

    @Column(name = "capacity")
    private Integer capacity;
}
