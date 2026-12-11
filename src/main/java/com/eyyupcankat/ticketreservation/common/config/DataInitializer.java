package com.eyyupcankat.ticketreservation.common.config;

import com.eyyupcankat.ticketreservation.event.dto.EventMetadataDto;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import com.eyyupcankat.ticketreservation.event.repository.EventRepository;
import com.eyyupcankat.ticketreservation.payment.enums.SubMerchantType;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import com.eyyupcankat.ticketreservation.venue.entity.MongoVenueSeatMap;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import com.eyyupcankat.ticketreservation.venue.repository.MongoVenueMapRepository;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Geliştirme ortamı (dev profile) için başlangıç test verilerini tohumlayan (data seeding) bileşen.
 *
 * <p>İş Kuralları ve Mimarisi:
 * - Yalnızca {@code @Profile("dev")} aktif olduğunda devreye girer.
 * - İdempotent: Admin kullanıcısı veritabanında zaten varsa tohumlama tekrarlanmaz (mükerrer kayıt engeli).
 * - Güvenli Kimlik Enjeksiyonu: Geliştirme ortamı başlangıç parolaları kaynak koda gömülmez;
 *   {@code DEV_SEED_ADMIN_PASSWORD} ve {@code DEV_SEED_ORGANIZER_PASSWORD} ortam değişkenlerinden enjekte edilir.
 *   Bu değişkenler tanımlı değilse tohumlama fail-secure yaklaşımla atlanır.
 * - Polyglot Persistence: İlişkisel veriler (User, Venue, Event) PostgreSQL'e,
 *   büyük salon krokisi ise MongoDB'ye kaydedilir.
 * - Tohumlanan Veriler:
 *   1. 1 Admin (onaylı)
 *   2. 2 Organizatör (1 onaylı, 1 onaysız)
 *   3. 3 Mekan (Zorlu PSM, Volkswagen Arena, Congresium Ankara)
 *   4. 1 MongoDB Salon Krokisi (Zorlu PSM için VIP, Ana Salon ve Balkon blokları)
 *   5. 1 Büyük Konser (Coldplay Dünya Turnesi - Zorlu PSM)
 */
@Slf4j
@Component
@Profile("dev")
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final UserRepository userRepository;
    private final VenueRepository venueRepository;
    private final EventRepository eventRepository;
    private final MongoVenueMapRepository mongoVenueMapRepository;
    private final PasswordEncoder passwordEncoder;

    // Parolalar final değildir; @RequiredArgsConstructor imzasını ve Mockito @InjectMocks yapısını bozmadan
    // @Value ile Spring ortam değişkenlerinden (.env) enjekte edilir.
    @Value("${app.seed.admin-password:}")
    private String devAdminPassword;

    @Value("${app.seed.organizer-password:}")
    private String devOrganizerPassword;

    @Override
    public void run(String... args) {
        log.info("Checking if development data seeding is required...");

        if (userRepository.existsByEmailIgnoreCase("admin@ticketreservation.com")) {
            log.info("Development seed data already initialized. Skipping DataInitializer.");
            return;
        }

        // Hassas gelistirme parolalari kod icine gomulmez; .env uzerinden tanimlanmamissa tohumlama guvenli sekilde atlanir.
        if (devAdminPassword == null || devAdminPassword.isBlank()
                || devOrganizerPassword == null || devOrganizerPassword.isBlank()) {
            log.warn("DEV_SEED_ADMIN_PASSWORD or DEV_SEED_ORGANIZER_PASSWORD is not configured. Skipping development data seeding.");
            return;
        }

        log.info("Starting development data seeding for 'dev' profile...");

        // 1. Kullanıcılar (1 Admin, 2 Organizatör) - Parolalar BCrypt ile hash'lenir
        User admin = User.builder()
                .email("admin@ticketreservation.com")
                .password(passwordEncoder.encode(devAdminPassword))
                .role(Role.ADMIN)
                .isVerified(true)
                .build();

        User verifiedOrganizer = User.builder()
                .email("organizer1@ticketreservation.com")
                .password(passwordEncoder.encode(devOrganizerPassword))
                .role(Role.ORGANIZER)
                .isVerified(true)
                .subMerchantKey("mock-sub-merchant-organizer1")
                .subMerchantType(SubMerchantType.PERSONAL)
                .identityMasked("*******1234")
                .ibanMasked("TR** **** **** **** **34")
                .build();

        User unverifiedOrganizer = User.builder()
                .email("organizer2@ticketreservation.com")
                .password(passwordEncoder.encode(devOrganizerPassword))
                .role(Role.ORGANIZER)
                .isVerified(false)
                .build();

        List<User> savedUsers = userRepository.saveAll(List.of(admin, verifiedOrganizer, unverifiedOrganizer));
        log.info("Seeded 3 users (1 Admin, 2 Organizers).");

        // 2. Mekanlar (3 Mekan)
        Venue zorluPsm = Venue.builder()
                .name("Zorlu PSM")
                .city("Istanbul")
                .address("Levazim Mah. Koru Sok. No:2, Besiktas")
                .capacity(5000)
                .build();

        Venue volkswagenArena = Venue.builder()
                .name("Volkswagen Arena")
                .city("Istanbul")
                .address("Huzur Mah. Maslak Ayazaga Cad. No:4, Sariyer")
                .capacity(5800)
                .build();

        Venue congresiumAnkara = Venue.builder()
                .name("Congresium Ankara")
                .city("Ankara")
                .address("Sogutozu, 2176. Sk. No:8, Cankaya")
                .capacity(3100)
                .build();

        Venue savedZorlu = venueRepository.save(zorluPsm);
        venueRepository.saveAll(List.of(volkswagenArena, congresiumAnkara));
        log.info("Seeded 3 venues (Zorlu PSM, Volkswagen Arena, Congresium Ankara).");

        // 3. MongoDB Salon Krokisi (Zorlu PSM için NoSQL dökümanı)
        String layoutJson = """
                {
                  "venueName": "Zorlu PSM",
                  "sections": [
                    { "name": "VIP", "rows": 10, "seatsPerRow": 20 },
                    { "name": "Main Floor", "rows": 30, "seatsPerRow": 50 },
                    { "name": "Balcony", "rows": 20, "seatsPerRow": 40 }
                  ]
                }
                """;

        MongoVenueSeatMap seatMap = MongoVenueSeatMap.builder()
                .venueId(savedZorlu.getId())
                .layoutJson(layoutJson.strip())
                .build();
        mongoVenueMapRepository.save(seatMap);
        log.info("Seeded MongoDB seat map layout for venueId=[{}]", savedZorlu.getId());

        // 4. Büyük Konser Etkinliği
        EventMetadataDto eventMetadata = EventMetadataDto.builder()
                .artists(List.of("Coldplay"))
                .doorsOpenTime("18:30")
                .ageRestriction(18)
                .guidelines(List.of("Profesyonel kamera sokulamaz", "Dışarıdan yiyecek-içecek getirilemez"))
                .extraAttributes(Map.of(
                        "tour", "Music of the Spheres World Tour",
                        "category", "ROCK"
                ))
                .build();

        Event concert = Event.builder()
                .userId(savedUsers.get(1).getId()) // verifiedOrganizer
                .venueId(savedZorlu.getId())
                .venueName(savedZorlu.getName())
                .venueAddress(savedZorlu.getAddress())
                .name("Coldplay - Music of the Spheres World Tour")
                .date(LocalDateTime.now().plusMonths(2))
                .endDate(LocalDateTime.now().plusMonths(2).plusHours(3))
                .status(EventStatus.PUBLISHED)
                .isVerified(true)
                .eventDetails(eventMetadata)
                .build();

        eventRepository.save(concert);
        log.info("Seeded concert event [{}] for venue [{}]", concert.getName(), savedZorlu.getName());

        log.info("Development data seeding completed successfully!");
    }
}

