package com.eyyupcankat.ticketreservation.seat.service;

import com.eyyupcankat.ticketreservation.common.auditing.AuditorAwareImpl;
import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.seat.dto.SeatBulkCreateRequestDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatBulkCreateResponseDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatRowSpecDto;
import com.eyyupcankat.ticketreservation.seat.dto.SeatSectionSpecDto;
import com.eyyupcankat.ticketreservation.seat.entity.Seat;
import com.eyyupcankat.ticketreservation.seat.enums.SeatStatus;
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.Rollback;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 50.000 Koltuklu Toplu Üretim Performans ve Hibrit Domain Kuralları Entegrasyon Testi.
 *
 * <p>Hedef:
 * - 50.000 koltuğun {@code JdbcTemplate.batchUpdate()} ile optimize sürede basılması.
 * - Hibrit bölüm/sıra modeli ile veritabanına doğru format ve fiyatla kayıt atılması.
 * - İdempotensi (mükerrer üretim) engellemesi.
 * - Mekan kapasite aşımı kontrolü.
 */
@Slf4j
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({SeatGenerationServiceImpl.class, AuditorAwareImpl.class})
@DisplayName("Seat Bulk Generation Integration & Performance Test")
class SeatGenerationIntegrationTest {

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private SeatGenerationService seatGenerationService;

    @Autowired
    private SeatRepository seatRepository;

    @Test
    @Rollback
    @DisplayName("50.000 koltuk JdbcTemplate batchUpdate ile optimize sürede ve veri kaybı olmadan basılmalıdır")
    void shouldGenerate50000SeatsEfficientlyAndPreserveDataIntegrity() {
        // 1. Arrange: Organizatör ve Etkinlik oluşturulur
        User organizer = User.builder()
                .email("organizer.bulk@example.com")
                .password("secret123")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .build();
        entityManager.persistAndFlush(organizer);

        LocalDateTime eventDate = LocalDateTime.now().plusMonths(2);
        Event event = Event.builder()
                .userId(organizer.getId())
                .name("Giant Stadium Concert")
                .date(eventDate)
                .endDate(eventDate.plusHours(3))
                .venueName("Ataturk Olympic Stadium")
                .venueAddress("Basaksehir, Istanbul")
                .status(EventStatus.PUBLISHED)
                .build();
        entityManager.persistAndFlush(event);
        entityManager.clear();

        final int targetSeatCount = 50_000;
        final BigDecimal seatPrice = BigDecimal.valueOf(350.00);
        final String seatPrefix = "OLYMPIC";

        // 2. Act: 50.000 koltuk üretimi ve süre ölçümü
        long startTime = System.currentTimeMillis();
        int insertedCount = seatGenerationService.generateSeats(
                event.getId(),
                targetSeatCount,
                seatPrice,
                seatPrefix
        );
        long elapsedMillis = System.currentTimeMillis() - startTime;

        log.info("PERFORMANCE REPORT: Generated [{}] seats in [{}] ms ({} sec)",
                insertedCount, elapsedMillis, String.format("%.2f", elapsedMillis / 1000.0));

        // 3. Assert: Toplam sayı doğrulaması
        assertThat(insertedCount).isEqualTo(targetSeatCount);

        long countInDb = seatRepository.countByEventIdAndStatus(event.getId(), SeatStatus.AVAILABLE);
        assertThat(countInDb).isEqualTo(targetSeatCount);

        // 4. Veri Bütünlüğü Doğrulaması: İlk Koltuk (OLYMPIC-1)
        Optional<Seat> firstSeatOpt = seatRepository.findByEventIdAndSeatCode(event.getId(), "OLYMPIC-1");
        assertThat(firstSeatOpt).isPresent();
        Seat firstSeat = firstSeatOpt.get();
        assertThat(firstSeat.getPrice()).isEqualByComparingTo(seatPrice);
        assertThat(firstSeat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
        assertThat(firstSeat.getVersion()).isEqualTo(0L);
        assertThat(firstSeat.getIsDeleted()).isFalse();
        assertThat(firstSeat.getCreatedBy()).isEqualTo("system");

        // 5. Veri Bütünlüğü Doğrulaması: Son Koltuk (OLYMPIC-50000)
        Optional<Seat> lastSeatOpt = seatRepository.findByEventIdAndSeatCode(event.getId(), "OLYMPIC-50000");
        assertThat(lastSeatOpt).isPresent();
        Seat lastSeat = lastSeatOpt.get();
        assertThat(lastSeat.getPrice()).isEqualByComparingTo(seatPrice);
        assertThat(lastSeat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
        assertThat(lastSeat.getVersion()).isEqualTo(0L);

        // 6. Performans Doğrulaması: 50.000 koltuk JDBC batch ile 10 saniyenin altında tamamlanmalıdır
        assertThat(elapsedMillis)
                .as("50,000 seat batch insert must complete within 10 seconds")
                .isLessThan(10_000L);
    }

    @Test
    @Rollback
    @DisplayName("Bölüm ve sıra bazlı koltuk üretimi veritabanına doğru format ve fiyatlarla yazılmalıdır")
    void shouldGenerateSeatsFromSectionsWithCorrectCodesAndPrices() {
        // Arrange
        User organizer = User.builder()
                .email("organizer.sections@example.com")
                .password("secret123")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .build();
        entityManager.persistAndFlush(organizer);

        LocalDateTime eventDate = LocalDateTime.now().plusMonths(1);
        Event event = Event.builder()
                .userId(organizer.getId())
                .name("Jazz Festival")
                .date(eventDate)
                .endDate(eventDate.plusHours(3))
                .venueName("Zorlu PSM Main Stage")
                .status(EventStatus.PUBLISHED)
                .build();
        entityManager.persistAndFlush(event);
        entityManager.clear();

        SeatBulkCreateRequestDto request = SeatBulkCreateRequestDto.builder()
                .eventId(event.getId())
                .sections(List.of(
                        // Sıralı: VIP-A-1, VIP-A-2, VIP-B-1, VIP-B-2 (4 koltuk, 750 TL)
                        SeatSectionSpecDto.builder()
                                .sectionCode("VIP")
                                .rowCount(2)
                                .seatsPerRow(2)
                                .price(BigDecimal.valueOf(750.00))
                                .build(),
                        // Sırasız / Genel Giriş: GA-1, GA-2, GA-3 (3 koltuk, 150 TL)
                        SeatSectionSpecDto.builder()
                                .sectionCode("GA")
                                .rowCount(0)
                                .seatsPerRow(3)
                                .price(BigDecimal.valueOf(150.00))
                                .build()
                ))
                .build();

        // Act
        SeatBulkCreateResponseDto response = seatGenerationService.generateSeats(request);

        // Assert
        assertThat(response.getGeneratedCount()).isEqualTo(7);

        // VIP-A-1 kontrolü
        Seat vipA1 = seatRepository.findByEventIdAndSeatCode(event.getId(), "VIP-A-1").orElseThrow();
        assertThat(vipA1.getPrice()).isEqualByComparingTo(BigDecimal.valueOf(750.00));
        assertThat(vipA1.getCreatedBy()).isEqualTo("system");

        // VIP-B-2 kontrolü
        Seat vipB2 = seatRepository.findByEventIdAndSeatCode(event.getId(), "VIP-B-2").orElseThrow();
        assertThat(vipB2.getPrice()).isEqualByComparingTo(BigDecimal.valueOf(750.00));

        // GA-1 kontrolü
        Seat ga1 = seatRepository.findByEventIdAndSeatCode(event.getId(), "GA-1").orElseThrow();
        assertThat(ga1.getPrice()).isEqualByComparingTo(BigDecimal.valueOf(150.00));
    }

    @Test
    @Rollback
    @DisplayName("Aynı etkinlik için mükerrer üretim çağrıldığında SEATS_ALREADY_GENERATED fırlatılmalıdır")
    void shouldThrowWhenSeatsAlreadyGeneratedForEvent() {
        // Arrange
        User organizer = User.builder()
                .email("organizer.dup@example.com")
                .password("secret123")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .build();
        entityManager.persistAndFlush(organizer);

        LocalDateTime eventDate = LocalDateTime.now().plusMonths(1);
        Event event = Event.builder()
                .userId(organizer.getId())
                .name("Rock Show")
                .date(eventDate)
                .endDate(eventDate.plusHours(3))
                .status(EventStatus.PUBLISHED)
                .build();
        entityManager.persistAndFlush(event);
        entityManager.clear();

        // İlk üretim başarılı
        seatGenerationService.generateSeats(event.getId(), 10, BigDecimal.valueOf(50.00), "A");

        // İkinci üretim mükerrerlik hatası vermeli
        assertThatThrownBy(() -> seatGenerationService.generateSeats(event.getId(), 5, BigDecimal.valueOf(50.00), "B"))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEATS_ALREADY_GENERATED));
    }

    @Test
    @Rollback
    @DisplayName("Üretilecek koltuk sayısı mekan kapasitesini aştığında VENUE_CAPACITY_EXCEEDED fırlatılmalıdır")
    void shouldThrowWhenVenueCapacityExceeded() {
        // Arrange: Kapasitesi 50 olan mekan
        Venue venue = Venue.builder()
                .name("Intimate Theater")
                .city("Istanbul")
                .address("Beyoglu")
                .capacity(50)
                .build();
        entityManager.persistAndFlush(venue);

        User organizer = User.builder()
                .email("organizer.cap@example.com")
                .password("secret123")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .build();
        entityManager.persistAndFlush(organizer);

        LocalDateTime eventDate = LocalDateTime.now().plusMonths(1);
        Event event = Event.builder()
                .userId(organizer.getId())
                .venueId(venue.getId())
                .venueName(venue.getName())
                .name("Acoustic Night")
                .date(eventDate)
                .endDate(eventDate.plusHours(3))
                .status(EventStatus.PUBLISHED)
                .build();
        entityManager.persistAndFlush(event);
        entityManager.clear();

        // Act & Assert: 51 koltuk üretmeye kalkışınca hata fırlatmalı
        assertThatThrownBy(() -> seatGenerationService.generateSeats(event.getId(), 51, BigDecimal.valueOf(100.00), "T"))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.VENUE_CAPACITY_EXCEEDED));
    }

    @Test
    @Rollback
    @DisplayName("Amfitiyatro / Yamuk düzen (değişken sıralı) koltuklar veritabanına doğru format ve fiyatlarla yazılmalıdır")
    void shouldGenerateAmphitheaterVariableRowsCorrectlyInDatabase() {
        // Arrange
        User organizer = User.builder()
                .email("organizer.amphi@example.com")
                .password("secret123")
                .role(Role.ORGANIZER)
                .isVerified(true)
                .build();
        entityManager.persistAndFlush(organizer);

        LocalDateTime eventDate = LocalDateTime.now().plusMonths(1);
        Event event = Event.builder()
                .userId(organizer.getId())
                .name("Ancient Amphitheater Concert")
                .date(eventDate)
                .endDate(eventDate.plusHours(3))
                .status(EventStatus.PUBLISHED)
                .build();
        entityManager.persistAndFlush(event);
        entityManager.clear();

        SeatBulkCreateRequestDto request = SeatBulkCreateRequestDto.builder()
                .eventId(event.getId())
                .sections(List.of(
                        SeatSectionSpecDto.builder()
                                .sectionCode("ORCHESTRA")
                                .price(BigDecimal.valueOf(250.00))
                                .rows(List.of(
                                        // Sıra 1: 3 koltuk (ORCHESTRA-A-1..3, 250 TL)
                                        SeatRowSpecDto.builder().rowLabel("A").seatCount(3).build(),
                                        // Sıra 2: 5 koltuk (ORCHESTRA-B-1..5, 250 TL)
                                        SeatRowSpecDto.builder().rowLabel("B").seatCount(5).build(),
                                        // Sıra 3: Özel ön sıra, 4 koltuk (ORCHESTRA-FRONT-1..4, 400 TL)
                                        SeatRowSpecDto.builder().rowLabel("FRONT").seatCount(4).price(BigDecimal.valueOf(400.00)).build()
                                ))
                                .build()
                ))
                .build();

        // Act
        SeatBulkCreateResponseDto response = seatGenerationService.generateSeats(request);

        // Assert
        assertThat(response.getGeneratedCount()).isEqualTo(12); // 3 + 5 + 4 = 12

        // ORCHESTRA-A-1
        Seat seatA1 = seatRepository.findByEventIdAndSeatCode(event.getId(), "ORCHESTRA-A-1").orElseThrow();
        assertThat(seatA1.getPrice()).isEqualByComparingTo(BigDecimal.valueOf(250.00));

        // ORCHESTRA-B-5
        Seat seatB5 = seatRepository.findByEventIdAndSeatCode(event.getId(), "ORCHESTRA-B-5").orElseThrow();
        assertThat(seatB5.getPrice()).isEqualByComparingTo(BigDecimal.valueOf(250.00));

        // ORCHESTRA-FRONT-4 ile özel fiyat doğrulaması
        Seat seatFront4 = seatRepository.findByEventIdAndSeatCode(event.getId(), "ORCHESTRA-FRONT-4").orElseThrow();
        assertThat(seatFront4.getPrice()).isEqualByComparingTo(BigDecimal.valueOf(400.00));
    }
}
