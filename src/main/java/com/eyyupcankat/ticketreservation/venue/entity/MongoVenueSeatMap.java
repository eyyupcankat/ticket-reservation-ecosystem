package com.eyyupcankat.ticketreservation.venue.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.util.UUID;

/**
 * MongoDB Document for storing massive venue seat layout maps (e.g. 50,000 seat layouts)
 * without bloating relational tables or incurring high SQL JOIN costs.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "venue_seat_maps")
public class MongoVenueSeatMap {

    @Id
    private String id;

    @Indexed(unique = true)
    @Field("venue_id")
    private UUID venueId;

    @Field("layout_json")
    private String layoutJson;
}
