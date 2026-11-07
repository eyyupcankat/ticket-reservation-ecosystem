package com.eyyupcankat.ticketreservation.venue.specification;

import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import jakarta.persistence.criteria.Predicate;
import lombok.Builder;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Spring Data JPA Criteria API specification for Venue dynamic search and
 * multi-tenant visibility scoping.
 *
 * <p>
 * Kurallar:
 * <ul>
 * <li>İsim içinde büyük/küçük harf duyarsız arama (LIKE %name%).</li>
 * <li>Şehir için büyük/küçük harf duyarsız eşitlik.</li>
 * <li>Görünürlük: Admin için tüm mekanlar, diğer roller için yalnızca genel
 * (Global) mekanlar ve kendi özel mekanları.</li>
 * </ul>
 */
@Builder
public final class VenueSpecification {

    private VenueSpecification() {
    }

    /**
     * Verilen kriterlere ve görünürlük yetkisine göre dinamik {@link Specification}
     * üretir.
     *
     * @param name             aranacak mekan adı (opsiyonel)
     * @param city             aranacak şehir (opsiyonel)
     * @param allowedCreatedBy erişimine izin verilen e-posta adresleri (Adminler,
     *                         SYSTEM ve o anki organizatör)
     * @param isAllVisible     Admin süper kullanıcı yetkisi (true ise görünürlük
     *                         kısıtı uygulanmaz)
     * @return JPA Specification predicate nesnesi
     */
    public static Specification<Venue> filterBy(
            String name,
            String city,
            Collection<String> allowedCreatedBy,
            boolean isAllVisible) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            if (StringUtils.hasText(name)) {
                predicates.add(cb.like(
                        cb.lower(root.get("name")),
                        "%" + name.trim().toLowerCase() + "%"));
            }

            if (StringUtils.hasText(city)) {
                predicates.add(cb.equal(
                        cb.lower(root.get("city")),
                        city.trim().toLowerCase()));
            }

            if (!isAllVisible) {
                if (allowedCreatedBy == null || allowedCreatedBy.isEmpty()) {
                    predicates.add(cb.disjunction());
                } else {
                    predicates.add(root.get("createdBy").in(allowedCreatedBy));
                }
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}
