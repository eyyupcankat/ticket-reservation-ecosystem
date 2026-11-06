package com.eyyupcankat.ticketreservation.seat.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.seat.dto.SeatBulkCreateRequestDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatBulkCreateResponseDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatCreateDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatRowSpecDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatSectionSpecDto;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.AuditorAware;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Production implementation of {@link SeatGenerationService}.
 *
 * <p>
 * Özellikler ve Mimari Prensipler:
 * - Tam Generic Bölüm ve Sıra Modeli: Amfitiyatro / Yamuk salonlar için satır
 * satır değişken koltuk sayıları (A:10, B:12, C:15).
 * - Eşit Sıralı ve Ayakta / Kategorili Giriş (VIP-A-1, SAHNE-ONU-1).
 * - İdempotensi: Mükerrer üretim girişimlerini engeller
 * (SEATS_ALREADY_GENERATED).
 * - Mekan Kapasitesi Kontrolü: Mekan kapasitesini aşan üretimleri engeller
 * (VENUE_CAPACITY_EXCEEDED).
 * - JPA Auditing Entegrasyonu: İşlemi yapan organizatörün bilgisi
 * {@link AuditorAware} ile JDBC seviyesine aktarılır.
 * - Performans: 1.000'lik paketler (chunks) halinde
 * {@code JdbcTemplate.batchUpdate()} ve JSR-310 LocalDateTime setObject.
 * - Atomik İşlem: Tek bir {@code @Transactional} sınırında işletilir; hata
 * anında rollback edilir.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SeatGenerationServiceImpl implements SeatGenerationService {

    public static final int BATCH_SIZE = 1000;

    private static final String INSERT_SEAT_SQL = "INSERT INTO seats (id, event_id, seat_code, price, status, version, created_at, updated_at, created_by, last_modified_by, is_deleted) "
            +
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

    private final JdbcTemplate jdbcTemplate;
    private final EventRepository eventRepository;
    private final SeatRepository seatRepository;
    private final VenueRepository venueRepository;
    private final AuditorAware<String> auditorAware;

    @Override
    @Transactional
    public SeatBulkCreateResponseDto generateSeats(SeatBulkCreateRequestDto requestDto) {
        if (requestDto == null || requestDto.getEventId() == null) {
            throw new BaseException(MessageType.INVALID_SEAT_GENERATION_REQUEST, "Event ID cannot be null");
        }

        List<SeatCreateDto> items;

        if (requestDto.getSections() != null && !requestDto.getSections().isEmpty()) {
            items = buildSeatsFromSections(requestDto.getSections());
        } else {
            if (requestDto.getTotalSeats() == null || requestDto.getTotalSeats() <= 0) {
                throw new BaseException(MessageType.INVALID_SEAT_GENERATION_REQUEST,
                        "Total seats must be greater than zero when sections are not specified.");
            }
            if (requestDto.getBasePrice() == null || requestDto.getBasePrice().compareTo(BigDecimal.ZERO) < 0) {
                throw new BaseException(MessageType.INVALID_SEAT_GENERATION_REQUEST,
                        "Base price must be equal or greater than zero when sections are not specified.");
            }
            String safePrefix = (requestDto.getSeatCodePrefix() == null || requestDto.getSeatCodePrefix().isBlank())
                    ? "SEAT"
                    : requestDto.getSeatCodePrefix().trim();

            items = new ArrayList<>(requestDto.getTotalSeats());
            for (int i = 1; i <= requestDto.getTotalSeats(); i++) {
                items.add(new SeatCreateDto(safePrefix + "-" + i, requestDto.getBasePrice()));
            }
        }

        int count = generateSeats(requestDto.getEventId(), items);

        return SeatBulkCreateResponseDto.builder()
                .eventId(requestDto.getEventId())
                .generatedCount(count)
                .message(String.format("Successfully generated %d seats for event %s", count, requestDto.getEventId()))
                .build();
    }

    @Override
    @Transactional
    public int generateSeats(UUID eventId, int totalSeats, BigDecimal basePrice, String prefix) {
        if (totalSeats <= 0) {
            throw new BaseException(MessageType.INVALID_SEAT_GENERATION_REQUEST,
                    "Total seats must be greater than zero");
        }
        if (basePrice == null || basePrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new BaseException(MessageType.INVALID_SEAT_GENERATION_REQUEST,
                    "Base price must be equal or greater than zero");
        }

        String safePrefix = (prefix == null || prefix.isBlank()) ? "SEAT" : prefix.trim();

        List<SeatCreateDto> items = new ArrayList<>(totalSeats);
        for (int i = 1; i <= totalSeats; i++) {
            items.add(new SeatCreateDto(safePrefix + "-" + i, basePrice));
        }

        return generateSeats(eventId, items);
    }

    @Override
    @Transactional
    public int generateSeats(UUID eventId, List<SeatCreateDto> seats) {
        if (seats == null || seats.isEmpty()) {
            return 0;
        }

        // 1. Etkinlik doğrulaması
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new BaseException(MessageType.EVENT_NOT_FOUND, "id", eventId.toString()));

        if (EventStatus.CANCELLED.equals(event.getStatus())) {
            throw new BaseException(MessageType.EVENT_ALREADY_CANCELLED, eventId.toString());
        }

        // 2. İdempotensi / Mükerrer Üretim Kontrolü
        if (seatRepository.existsByEventId(eventId)) {
            throw new BaseException(MessageType.SEATS_ALREADY_GENERATED, eventId.toString());
        }

        // 3. Mekan Kapasitesi Kontrolü
        if (event.getVenueId() != null) {
            Venue venue = venueRepository.findById(event.getVenueId())
                    .orElseThrow(
                            () -> new BaseException(MessageType.VENUE_NOT_FOUND, "id", event.getVenueId().toString()));

            if (venue.getCapacity() != null && seats.size() > venue.getCapacity()) {
                throw new BaseException(
                        MessageType.VENUE_CAPACITY_EXCEEDED,
                        seats.size(),
                        venue.getCapacity(),
                        venue.getName());
            }
        }

        // 4. AuditorAware üzerinden aktif kullanıcı (yoksa SYSTEM)
        String currentAuditor = auditorAware.getCurrentAuditor().orElse("SYSTEM");

        long startTime = System.currentTimeMillis();
        int totalInserted = 0;
        LocalDateTime now = LocalDateTime.now();

        // 5. 1.000'lik paketler (chunks) halinde JDBC Batch Insert
        for (int i = 0; i < seats.size(); i += BATCH_SIZE) {
            List<SeatCreateDto> batch = seats.subList(i, Math.min(i + BATCH_SIZE, seats.size()));

            jdbcTemplate.batchUpdate(INSERT_SEAT_SQL, new BatchPreparedStatementSetter() {
                @Override
                public void setValues(PreparedStatement ps, int idx) throws SQLException {
                    SeatCreateDto seat = batch.get(idx);
                    ps.setObject(1, UUID.randomUUID());
                    ps.setObject(2, eventId);
                    ps.setString(3, seat.getSeatCode());
                    ps.setBigDecimal(4, seat.getPrice());
                    ps.setString(5, SeatStatus.AVAILABLE.name());
                    ps.setLong(6, 0L);
                    ps.setObject(7, now);
                    ps.setObject(8, now);
                    ps.setString(9, currentAuditor);
                    ps.setString(10, currentAuditor);
                    ps.setBoolean(11, false);
                }

                @Override
                public int getBatchSize() {
                    return batch.size();
                }
            });

            totalInserted += batch.size();
        }

        long duration = System.currentTimeMillis() - startTime;
        log.info("Bulk inserted [{}] seats for eventId=[{}] by [{}] in [{} ms] using [{}] batch chunks",
                totalInserted, eventId, currentAuditor, duration, (seats.size() + BATCH_SIZE - 1) / BATCH_SIZE);

        return totalInserted;
    }

    /**
     * Bölüm listesini ayrıştırarak koltuk listesini üretir.
     */
    private List<SeatCreateDto> buildSeatsFromSections(List<SeatSectionSpecDto> sections) {
        List<SeatCreateDto> items = new ArrayList<>();
        for (SeatSectionSpecDto section : sections) {
            validateSection(section);
            String code = section.getSectionCode().trim();
            BigDecimal sectionPrice = section.getPrice();

            // 1. Durum: Satır satır özelleştirilmiş düzen (Örn: Amfitiyatro / Değişken
            // koltuk sayılı sıralar)
            if (section.getRows() != null && !section.getRows().isEmpty()) {
                int autoRowIdx = 1;
                for (SeatRowSpecDto row : section.getRows()) {
                    if (row.getSeatCount() == null || row.getSeatCount() <= 0) {
                        throw new BaseException(MessageType.INVALID_SEAT_GENERATION_REQUEST,
                                String.format("Row seat count must be greater than zero in section '%s'", code));
                    }
                    String rowLabel = (row.getRowLabel() != null && !row.getRowLabel().isBlank())
                            ? row.getRowLabel().trim()
                            : getRowLetter(autoRowIdx);
                    BigDecimal price = (row.getPrice() != null && row.getPrice().compareTo(BigDecimal.ZERO) >= 0)
                            ? row.getPrice()
                            : sectionPrice;

                    for (int s = 1; s <= row.getSeatCount(); s++) {
                        items.add(new SeatCreateDto(code + "-" + rowLabel + "-" + s, price));
                    }
                    autoRowIdx++;
                }
            }
            // 2. Durum: Eşit sıralı düzen (rowCount > 0 ve seatsPerRow)
            else if (section.getRowCount() != null && section.getRowCount() > 0) {
                int seatsPerRow = section.getSeatsPerRow();
                for (int r = 1; r <= section.getRowCount(); r++) {
                    String rowLetter = getRowLetter(r);
                    for (int s = 1; s <= seatsPerRow; s++) {
                        items.add(new SeatCreateDto(code + "-" + rowLetter + "-" + s, sectionPrice));
                    }
                }
            }
            // 3. Durum: Sırasız / Genel Giriş / Kategori düzeni (Örn: SAHNE-ONU-1..100)
            else {
                int seatsCount = section.getSeatsPerRow();
                for (int s = 1; s <= seatsCount; s++) {
                    items.add(new SeatCreateDto(code + "-" + s, sectionPrice));
                }
            }
        }
        return items;
    }

    private void validateSection(SeatSectionSpecDto section) {
        if (section == null) {
            throw new BaseException(MessageType.INVALID_SEAT_GENERATION_REQUEST, "Section specification cannot be null");
        }
        if (section.getSectionCode() == null || section.getSectionCode().isBlank()) {
            throw new BaseException(MessageType.INVALID_SEAT_GENERATION_REQUEST, "Section code cannot be blank");
        }
        if (section.getPrice() == null || section.getPrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new BaseException(MessageType.INVALID_SEAT_GENERATION_REQUEST, "Section price must be equal or greater than zero");
        }
        boolean hasRows = section.getRows() != null && !section.getRows().isEmpty();
        boolean hasSeatsPerRow = section.getSeatsPerRow() != null && section.getSeatsPerRow() > 0;
        if (!hasRows && !hasSeatsPerRow) {
            throw new BaseException(MessageType.INVALID_SEAT_GENERATION_REQUEST,
                    String.format("Section '%s' must specify either custom 'rows' or 'seatsPerRow'", section.getSectionCode()));
        }
    }

    /**
     * Sıra numarasını Excel sütun formatındaki harfe dönüştürür.
     * 1 -> A, 26 -> Z, 27 -> AA, 28 -> AB ...
     */
    public static String getRowLetter(int rowNumber) {
        if (rowNumber <= 0) {
            throw new IllegalArgumentException("Row number must be greater than zero");
        }
        StringBuilder sb = new StringBuilder();
        int current = rowNumber;
        while (current > 0) {
            int rem = (current - 1) % 26;
            sb.append((char) ('A' + rem));
            current = (current - 1) / 26;
        }
        return sb.reverse().toString();
    }
}
