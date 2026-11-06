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
import com.eyyupcankat.ticketreservation.seat.repository.SeatRepository;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.AuditorAware;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Unit Tests for {@link SeatGenerationServiceImpl}.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("SeatGenerationService Unit Tests")
class SeatGenerationServiceTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Mock
    private EventRepository eventRepository;

    @Mock
    private SeatRepository seatRepository;

    @Mock
    private VenueRepository venueRepository;

    @Mock
    private AuditorAware<String> auditorAware;

    @InjectMocks
    private SeatGenerationServiceImpl seatGenerationService;

    private UUID eventId;
    private Event eventEntity;

    @BeforeEach
    void setUp() {
        eventId = UUID.randomUUID();
        eventEntity = Event.builder()
                .name("Rock Concert")
                .status(EventStatus.PUBLISHED)
                .build();
        eventEntity.setId(eventId);
    }

    @Test
    @DisplayName("generateSeats: 2500 koltuk 1000'lik chunk'lar halinde 3 kez batchUpdate çağrısı yapmalıdır")
    void generateSeats_When2500Seats_ShouldCallBatchUpdateThreeTimes() {
        // GIVEN
        given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));
        given(seatRepository.existsByEventId(eventId)).willReturn(false);
        given(auditorAware.getCurrentAuditor()).willReturn(Optional.of("organizer@test.com"));
        given(jdbcTemplate.batchUpdate(anyString(), any(BatchPreparedStatementSetter.class)))
                .willReturn(new int[]{});

        // WHEN
        int result = seatGenerationService.generateSeats(eventId, 2500, BigDecimal.valueOf(150.00), "BLOCK_A");

        // THEN
        assertThat(result).isEqualTo(2500);
        verify(jdbcTemplate, times(3)).batchUpdate(anyString(), any(BatchPreparedStatementSetter.class));
    }

    @Test
    @DisplayName("generateSeats: Bölüm/kategori bazlı hibrit konfigürasyon ile koltuklar doğru formatta üretilmelidir")
    void generateSeats_WithSections_ShouldGenerateFormattedSeatsAndPrices() {
        // GIVEN
        given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));
        given(seatRepository.existsByEventId(eventId)).willReturn(false);
        given(auditorAware.getCurrentAuditor()).willReturn(Optional.of("organizer@test.com"));
        given(jdbcTemplate.batchUpdate(anyString(), any(BatchPreparedStatementSetter.class)))
                .willReturn(new int[]{});

        SeatBulkCreateRequestDto request = SeatBulkCreateRequestDto.builder()
                .eventId(eventId)
                .sections(List.of(
                        // Sıralı: VIP-A-1..2, VIP-B-1..2 (toplam 4 koltuk, 500 TL)
                        SeatSectionSpecDto.builder()
                                .sectionCode("VIP")
                                .rowCount(2)
                                .seatsPerRow(2)
                                .price(BigDecimal.valueOf(500.00))
                                .build(),
                        // Sırasız / Genel Giriş: GA-1..3 (toplam 3 koltuk, 100 TL)
                        SeatSectionSpecDto.builder()
                                .sectionCode("GA")
                                .rowCount(0)
                                .seatsPerRow(3)
                                .price(BigDecimal.valueOf(100.00))
                                .build()
                ))
                .build();

        // WHEN
        SeatBulkCreateResponseDto response = seatGenerationService.generateSeats(request);

        // THEN
        assertThat(response).isNotNull();
        assertThat(response.getGeneratedCount()).isEqualTo(7);
        verify(jdbcTemplate, times(1)).batchUpdate(anyString(), any(BatchPreparedStatementSetter.class));
    }

    @Test
    @DisplayName("generateSeats: DTO ile düz üretim çağrıldığında özet SeatBulkCreateResponseDto dönmelidir")
    void generateSeats_WithDto_FlatModel_ShouldReturnSummaryDto() {
        // GIVEN
        given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));
        given(seatRepository.existsByEventId(eventId)).willReturn(false);
        given(auditorAware.getCurrentAuditor()).willReturn(Optional.of("SYSTEM"));
        given(jdbcTemplate.batchUpdate(anyString(), any(BatchPreparedStatementSetter.class)))
                .willReturn(new int[]{});

        SeatBulkCreateRequestDto request = SeatBulkCreateRequestDto.builder()
                .eventId(eventId)
                .totalSeats(500)
                .basePrice(BigDecimal.valueOf(200.00))
                .seatCodePrefix("VIP")
                .build();

        // WHEN
        SeatBulkCreateResponseDto response = seatGenerationService.generateSeats(request);

        // THEN
        assertThat(response).isNotNull();
        assertThat(response.getEventId()).isEqualTo(eventId);
        assertThat(response.getGeneratedCount()).isEqualTo(500);
        assertThat(response.getMessage()).contains("Successfully generated 500 seats");
        verify(jdbcTemplate, times(1)).batchUpdate(anyString(), any(BatchPreparedStatementSetter.class));
    }

    @Test
    @DisplayName("generateSeats: BatchPreparedStatementSetter doğru JSR-310 setObject ve AuditorAware değerini set etmelidir")
    void generateSeats_ShouldSetPreparedStatementCorrectly() throws SQLException {
        // GIVEN
        given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));
        given(seatRepository.existsByEventId(eventId)).willReturn(false);
        given(auditorAware.getCurrentAuditor()).willReturn(Optional.of("organizer@rockfest.com"));

        ArgumentCaptor<BatchPreparedStatementSetter> setterCaptor =
                ArgumentCaptor.forClass(BatchPreparedStatementSetter.class);

        PreparedStatement mockPs = mock(PreparedStatement.class);

        // WHEN
        seatGenerationService.generateSeats(eventId, 1, BigDecimal.valueOf(100.00), "TEST");

        // THEN
        verify(jdbcTemplate).batchUpdate(anyString(), setterCaptor.capture());
        BatchPreparedStatementSetter setter = setterCaptor.getValue();
        assertThat(setter.getBatchSize()).isEqualTo(1);

        setter.setValues(mockPs, 0);
        verify(mockPs).setString(3, "TEST-1");
        verify(mockPs).setBigDecimal(4, BigDecimal.valueOf(100.00));
        verify(mockPs).setString(9, "organizer@rockfest.com");
        verify(mockPs).setString(10, "organizer@rockfest.com");
    }

    @Test
    @DisplayName("generateSeats: Mükerrer üretimde SEATS_ALREADY_GENERATED fırlatılmalıdır")
    void generateSeats_WhenSeatsAlreadyExist_ShouldThrowBaseException() {
        // GIVEN
        given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));
        given(seatRepository.existsByEventId(eventId)).willReturn(true);

        // WHEN + THEN
        assertThatThrownBy(() -> seatGenerationService.generateSeats(eventId, 50, BigDecimal.valueOf(50.00), "A"))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEATS_ALREADY_GENERATED));
    }

    @Test
    @DisplayName("generateSeats: Mekan kapasitesi aşıldığında VENUE_CAPACITY_EXCEEDED fırlatılmalıdır")
    void generateSeats_WhenVenueCapacityExceeded_ShouldThrowBaseException() {
        // GIVEN
        UUID venueId = UUID.randomUUID();
        eventEntity.setVenueId(venueId);

        Venue venue = Venue.builder()
                .name("Small Concert Hall")
                .city("Istanbul")
                .address("Kadikoy")
                .capacity(100)
                .build();

        given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));
        given(seatRepository.existsByEventId(eventId)).willReturn(false);
        given(venueRepository.findById(venueId)).willReturn(Optional.of(venue));

        // WHEN: 150 koltuk üretilmeye çalışılıyor ancak mekan kapasitesi 100
        assertThatThrownBy(() -> seatGenerationService.generateSeats(eventId, 150, BigDecimal.valueOf(50.00), "A"))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.VENUE_CAPACITY_EXCEEDED));
    }

    @Test
    @DisplayName("generateSeats: Etkinlik bulunamazsa EVENT_NOT_FOUND fırlatmalıdır")
    void generateSeats_WhenEventNotFound_ShouldThrowBaseException() {
        given(eventRepository.findById(eventId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> seatGenerationService.generateSeats(eventId, 100, BigDecimal.valueOf(50.00), "A"))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.EVENT_NOT_FOUND));
    }

    @Test
    @DisplayName("generateSeats: İptal edilmiş (CANCELLED) etkinliğe koltuk üretilemez")
    void generateSeats_WhenEventCancelled_ShouldThrowBaseException() {
        eventEntity.setStatus(EventStatus.CANCELLED);
        given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));

        assertThatThrownBy(() -> seatGenerationService.generateSeats(eventId, 100, BigDecimal.valueOf(50.00), "A"))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.EVENT_ALREADY_CANCELLED));
    }

    @Test
    @DisplayName("generateSeats: Sıfır veya negatif koltuk adedinde INVALID_SEAT_GENERATION_REQUEST fırlatılmalıdır")
    void generateSeats_WhenInvalidSeatCount_ShouldThrowBaseException() {
        assertThatThrownBy(() -> seatGenerationService.generateSeats(eventId, 0, BigDecimal.valueOf(50.00), "A"))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.INVALID_SEAT_GENERATION_REQUEST));

        assertThatThrownBy(() -> seatGenerationService.generateSeats(eventId, -5, BigDecimal.valueOf(50.00), "A"))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.INVALID_SEAT_GENERATION_REQUEST));
    }

    @Test
    @DisplayName("generateSeats: Negatif fiyat verildiğinde INVALID_SEAT_GENERATION_REQUEST fırlatılmalıdır")
    void generateSeats_WhenInvalidPrice_ShouldThrowBaseException() {
        assertThatThrownBy(() -> seatGenerationService.generateSeats(eventId, 100, BigDecimal.valueOf(-10.00), "A"))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.INVALID_SEAT_GENERATION_REQUEST));

        assertThatThrownBy(() -> seatGenerationService.generateSeats(eventId, 100, null, "A"))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.INVALID_SEAT_GENERATION_REQUEST));
    }

    @Test
    @DisplayName("generateSeats: Geçersiz bölüm yapılandırmasında INVALID_SEAT_GENERATION_REQUEST fırlatılmalıdır")
    void generateSeats_WhenInvalidSectionSpec_ShouldThrowBaseException() {
        SeatBulkCreateRequestDto emptySectionCodeRequest = SeatBulkCreateRequestDto.builder()
                .eventId(eventId)
                .sections(List.of(
                        SeatSectionSpecDto.builder()
                                .sectionCode("")
                                .seatsPerRow(10)
                                .price(BigDecimal.valueOf(100.00))
                                .build()
                ))
                .build();

        assertThatThrownBy(() -> seatGenerationService.generateSeats(emptySectionCodeRequest))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.INVALID_SEAT_GENERATION_REQUEST));
    }

    @Test
    @DisplayName("generateSeats: Boş veya null liste verildiğinde 0 dönmelidir")
    void generateSeats_WhenEmptyList_ShouldReturnZero() {
        assertThat(seatGenerationService.generateSeats(eventId, (List<SeatCreateDto>) null)).isZero();
        assertThat(seatGenerationService.generateSeats(eventId, Collections.emptyList())).isZero();
    }

    @Test
    @DisplayName("getRowLetter: Sıra numaralarını A-Z, AA-ZZ formatına doğru dönüştürmelidir")
    void getRowLetter_ShouldConvertCorrectly() {
        assertThat(SeatGenerationServiceImpl.getRowLetter(1)).isEqualTo("A");
        assertThat(SeatGenerationServiceImpl.getRowLetter(26)).isEqualTo("Z");
        assertThat(SeatGenerationServiceImpl.getRowLetter(27)).isEqualTo("AA");
        assertThat(SeatGenerationServiceImpl.getRowLetter(28)).isEqualTo("AB");
        assertThat(SeatGenerationServiceImpl.getRowLetter(52)).isEqualTo("AZ");
        assertThat(SeatGenerationServiceImpl.getRowLetter(53)).isEqualTo("BA");
        assertThat(SeatGenerationServiceImpl.getRowLetter(702)).isEqualTo("ZZ");
    }

    @Test
    @DisplayName("generateSeats: Amfitiyatro / Yamuk düzen (farklı sayıda koltuğu olan sıralar) ile üretim yapılmalıdır")
    void generateSeats_WithAmphitheaterVariableRows_ShouldGenerateExpectedSeats() {
        // GIVEN
        given(eventRepository.findById(eventId)).willReturn(Optional.of(eventEntity));
        given(seatRepository.existsByEventId(eventId)).willReturn(false);
        given(auditorAware.getCurrentAuditor()).willReturn(Optional.of("organizer@test.com"));
        given(jdbcTemplate.batchUpdate(anyString(), any(BatchPreparedStatementSetter.class)))
                .willReturn(new int[]{});

        SeatBulkCreateRequestDto request = SeatBulkCreateRequestDto.builder()
                .eventId(eventId)
                .sections(List.of(
                        SeatSectionSpecDto.builder()
                                .sectionCode("AMPHI")
                                .price(BigDecimal.valueOf(200.00))
                                .rows(List.of(
                                        SeatRowSpecDto.builder().rowLabel("A").seatCount(2).build(), // AMPHI-A-1, AMPHI-A-2 (200 TL)
                                        SeatRowSpecDto.builder().rowLabel("B").seatCount(3).build(), // AMPHI-B-1, AMPHI-B-2, AMPHI-B-3 (200 TL)
                                        SeatRowSpecDto.builder().rowLabel("VIP-C").seatCount(4).price(BigDecimal.valueOf(350.00)).build() // AMPHI-VIP-C-1..4 (350 TL)
                                ))
                                .build()
                ))
                .build();

        // WHEN
        SeatBulkCreateResponseDto response = seatGenerationService.generateSeats(request);

        // THEN
        assertThat(response).isNotNull();
        assertThat(response.getGeneratedCount()).isEqualTo(9); // 2 + 3 + 4 = 9
        verify(jdbcTemplate, times(1)).batchUpdate(anyString(), any(BatchPreparedStatementSetter.class));
    }

    @Test
    @DisplayName("generateSeats: Ne rows ne de seatsPerRow belirtilmemişse INVALID_SEAT_GENERATION_REQUEST fırlatılmalıdır")
    void generateSeats_WhenSectionHasNoRowsAndNoSeatsPerRow_ShouldThrowBaseException() {
        SeatBulkCreateRequestDto request = SeatBulkCreateRequestDto.builder()
                .eventId(eventId)
                .sections(List.of(
                        SeatSectionSpecDto.builder()
                                .sectionCode("INVALID_SEC")
                                .price(BigDecimal.valueOf(100.00))
                                .build()
                ))
                .build();

        assertThatThrownBy(() -> seatGenerationService.generateSeats(request))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.INVALID_SEAT_GENERATION_REQUEST));
    }

    @Test
    @DisplayName("SeatSectionSpecDto.calculateTotalSeats: Custom rows, uniform rows ve GA modellerinde doğru toplamı dönmelidir")
    void calculateTotalSeats_ShouldCalculateCorrectly() {
        // 1. Custom rows: 2 + 3 + 4 = 9
        SeatSectionSpecDto customRowsSection = SeatSectionSpecDto.builder()
                .sectionCode("A")
                .price(BigDecimal.TEN)
                .rows(List.of(
                        SeatRowSpecDto.builder().seatCount(2).build(),
                        SeatRowSpecDto.builder().seatCount(3).build(),
                        SeatRowSpecDto.builder().seatCount(4).build()
                ))
                .build();
        assertThat(customRowsSection.calculateTotalSeats()).isEqualTo(9);

        // 2. Uniform rows: 5 x 10 = 50
        SeatSectionSpecDto uniformSection = SeatSectionSpecDto.builder()
                .sectionCode("B")
                .price(BigDecimal.TEN)
                .rowCount(5)
                .seatsPerRow(10)
                .build();
        assertThat(uniformSection.calculateTotalSeats()).isEqualTo(50);

        // 3. GA: 100
        SeatSectionSpecDto gaSection = SeatSectionSpecDto.builder()
                .sectionCode("GA")
                .price(BigDecimal.TEN)
                .rowCount(0)
                .seatsPerRow(100)
                .build();
        assertThat(gaSection.calculateTotalSeats()).isEqualTo(100);
    }
}
