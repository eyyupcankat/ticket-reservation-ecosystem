package com.eyyupcankat.ticketreservation.venue.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.security.service.SecurityService;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import com.eyyupcankat.ticketreservation.venue.dto.VenueCreateRequestDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueResponseDto;
import com.eyyupcankat.ticketreservation.venue.dto.VenueUpdateRequestDto;
import com.eyyupcankat.ticketreservation.venue.entity.Venue;
import com.eyyupcankat.ticketreservation.venue.mapper.VenueMapper;
import com.eyyupcankat.ticketreservation.venue.repository.VenueRepository;
import com.eyyupcankat.ticketreservation.venue.specification.VenueSpecification;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * VenueService'in production implementasyonu.
 *
 * <p>SRP: Yalnızca Venue iş mantığını yönetir.
 * Çok katmanlı görünürlük (Global vs Organizer) ve adres bazlı fiziksel benzersizlik kurallarını uygular.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VenueServiceImpl implements VenueService {

    private final VenueRepository venueRepository;
    private final VenueMapper venueMapper;
    private final SecurityService securityService;
    private final UserRepository userRepository;

    /**
     * Yeni mekan kaydeder.
     *
     * <p>İş Kuralları (Adres Bazlı Benzersizlik & Rol Kapsamı):
     * 1. Admin isteklerinde: Sadece genel (Global) mekanlar taranır. Global bir mekan aynı şehir ve adreste mevcutsa reddedilir.
     * 2. Organizatör isteklerinde: Hem genel mekanlar hem de ilgili organizatörün kendi mekanları taranır.
     *    Aynı şehir ve adreste global veya kendi mekanı varsa DATA_INTEGRITY_VIOLATION fırlatılır.
     *
     * @param requestDto mekan oluşturma payload'ı
     * @return kaydedilen mekan DTO'su
     */
    @Override
    @Transactional
    public VenueResponseDto createVenue(VenueCreateRequestDto requestDto) {
        User currentUser = securityService.getAuthenticatedUser();

        Set<String> globalCreators = getGlobalCreatorEmails();

        String normalizedCity = requestDto.getCity().trim();
        String normalizedAddress = requestDto.getAddress().trim();

        if (Role.ADMIN.equals(currentUser.getRole())) {
            boolean globalExists = venueRepository.existsByCityIgnoreCaseAndAddressIgnoreCaseAndCreatedByIn(
                    normalizedCity, normalizedAddress, globalCreators);
            if (globalExists) {
                log.warn("Admin attempted to create duplicate global venue at [{}, {}]", normalizedCity, normalizedAddress);
                throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION,
                        "A global venue with the specified address already exists in the catalog.");
            }
        } else if (Role.ORGANIZER.equals(currentUser.getRole())) {
            boolean globalExists = venueRepository.existsByCityIgnoreCaseAndAddressIgnoreCaseAndCreatedByIn(
                    normalizedCity, normalizedAddress, globalCreators);
            if (globalExists) {
                log.warn("Organizer attempted to duplicate a global venue at [{}, {}]", normalizedCity, normalizedAddress);
                throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION,
                        "A global venue already exists at this address. Please use the existing venue.");
            }

            boolean myVenueExists = venueRepository.existsByCityIgnoreCaseAndAddressIgnoreCaseAndCreatedBy(
                    normalizedCity, normalizedAddress, currentUser.getEmail());
            if (myVenueExists) {
                log.warn("Organizer [{}] attempted to create duplicate venue at [{}, {}]",
                        currentUser.getEmail(), normalizedCity, normalizedAddress);
                throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION,
                        "You have already registered a venue at this address.");
            }
        }

        Venue venue = venueMapper.toEntity(requestDto);
        Venue saved = venueRepository.save(venue);
        log.info("Venue created with id=[{}] name=[{}] city=[{}] by=[{}]",
                saved.getId(), saved.getName(), saved.getCity(), currentUser.getEmail());
        return venueMapper.toResponseDto(saved);
    }

    /**
     * ID ile mekan getirir ve sonucu {@code venues} Redis önbelleğinde saklar.
     *
     * <p><b>Önbellek Güvenliği — Rol-Bağımsız (Role-Agnostic) DTO Kuralı:</b>
     * {@code key = "#id"} yalnızca tüm rollere aynı alanları dönen rol-bağımsız DTO'lar
     * ({@link VenueResponseDto}) döndürülürken güvenlidir. İleride rol/sahiplik kısıtlamaları
     * veya alan maskeleme eklenirse, yetkilendirme denetimi {@code @Cacheable} metodunun
     * dışında uygulanmalı ya da önbellek anahtarına rol/kapsam (role/scope) dahil edilmelidir.
     *
     * <p><b>Venue -&gt; Event Snapshot Politikası:</b>
     * Etkinlikler ({@code Event}) oluşturulurken veya güncellenirken mekanın adı ve adresi
     * ({@code venueName}, {@code venueAddress}) snapshot olarak etkinlik kaydına mühürlenir.
     * Bu nedenle {@link #updateVenue(UUID, VenueUpdateRequestDto)} çağrısı yalnızca {@code venues}
     * önbelleğini temizler; {@code events} önbelleğine dokunmaz.
     *
     * @param id getirilecek mekanın UUID'si
     * @return bulunan mekanın rol-bağımsız yanıt DTO'su
     */
    @Override
    @Cacheable(value = "venues", key = "#id")
    @Transactional(readOnly = true)
    public VenueResponseDto getVenueById(UUID id) {
        Venue venue = venueRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.VENUE_NOT_FOUND, "id", id.toString()));
        return venueMapper.toResponseDto(venue);
    }

    /**
     * Şehre göre mekanları sayfalı getirir.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<VenueResponseDto> getVenuesByCity(String city, Pageable pageable) {
        return getVenues(null, city, pageable);
    }

    /**
     * Mekanları isim, şehir ve çok katmanlı görünürlük yetkisine göre sayfalı listeler.
     *
     * <p>Görünürlük Kuralları:
     * - ADMIN: Tüm mekanları görür (isAllVisible = true).
     * - ORGANIZER: Global mekanlar + kendi oluşturduğu mekanlar.
     * - USER / Anonim: Yalnızca Global mekanlar.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<VenueResponseDto> getVenues(String name, String city, Pageable pageable) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean isAllVisible = false;
        Set<String> allowedCreators = new HashSet<>(getGlobalCreatorEmails());

        if (auth != null && auth.isAuthenticated() && !"anonymousUser".equalsIgnoreCase(auth.getName())) {
            boolean isAdmin = auth.getAuthorities().stream()
                    .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
            if (isAdmin) {
                isAllVisible = true;
            } else {
                // Organizatör veya User oturumu: kendi emaili de görünür listesine eklenir
                allowedCreators.add(auth.getName());
            }
        }

        Page<Venue> venues = venueRepository.findAll(
                VenueSpecification.filterBy(name, city, allowedCreators, isAllVisible),
                pageable
        );

        return venues.map(venueMapper::toResponseDto);
    }

    /**
     * Tüm aktif mekanları sayfalı getirir.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<VenueResponseDto> getAllVenues(Pageable pageable) {
        return getVenues(null, null, pageable);
    }

    /**
     * Mekanı soft-delete yapar ve {@code venues} önbelleğindeki ilgili kaydı temizler.
     */
    @Override
    @CacheEvict(value = "venues", key = "#id")
    @Transactional
    public void deleteVenue(UUID id) {
        Venue venue = venueRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.VENUE_NOT_FOUND, "id", id.toString()));
        venueRepository.delete(venue);
        log.info("Venue soft-deleted with id=[{}]", id);
    }

    /**
     * Mekan bilgilerini günceller (PUT /api/v1/venues/{id}) ve {@code venues} önbelleğini temizler.
     *
     * <p><b>İş Kuralları (Adres Bazlı Benzersizlik &amp; Rol Kapsamı):</b>
     * 1. Mekan veritabanında mevcut mu? (Bulunamazsa VENUE_NOT_FOUND).
     * 2. Admin isteklerinde: Sadece genel (Global) mekanlar taranır (kendi ID'si hariç).
     *    Aynı şehir ve adreste başka bir global mekan varsa DATA_INTEGRITY_VIOLATION fırlatılır.
     * 3. Organizatör isteklerinde: Hem genel mekanlar hem de o organizatörün kendi mekanları taranır (kendi ID'si hariç).
     *    Aynı şehir ve adreste başka bir global mekan veya organizatörün başka bir mekanı varsa DATA_INTEGRITY_VIOLATION fırlatılır.
     * 4. Alanlar güncellenir ve kaydedilir.
     *
     * <p><b>Venue -&gt; Event Snapshot Politikası:</b>
     * Etkinlikler mekan adını ve adresini snapshot olarak sakladığından bu metot yalnızca
     * {@code venues} önbelleğini temizler, {@code events} önbelleğini temizlemez.
     *
     * @param id         güncellenecek mekan UUID
     * @param requestDto güncellenecek mekan payload'ı
     * @return güncellenmiş mekan DTO'su
     */
    @Override
    @CacheEvict(value = "venues", key = "#id")
    @Transactional
    public VenueResponseDto updateVenue(UUID id, VenueUpdateRequestDto requestDto) {
        Venue venue = venueRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.VENUE_NOT_FOUND, "id", id.toString()));

        User currentUser = securityService.getAuthenticatedUser();
        Set<String> globalCreators = getGlobalCreatorEmails();

        String normalizedCity = requestDto.getCity().trim();
        String normalizedAddress = requestDto.getAddress().trim();

        if (Role.ADMIN.equals(currentUser.getRole())) {
            boolean globalExists = venueRepository.existsByCityIgnoreCaseAndAddressIgnoreCaseAndCreatedByInAndIdNot(
                    normalizedCity, normalizedAddress, globalCreators, id);
            if (globalExists) {
                log.warn("Admin attempted to update venue to duplicate global venue address at [{}, {}]", normalizedCity, normalizedAddress);
                throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION,
                        "A global venue with the specified address already exists in the catalog.");
            }
        } else if (Role.ORGANIZER.equals(currentUser.getRole())) {
            boolean globalExists = venueRepository.existsByCityIgnoreCaseAndAddressIgnoreCaseAndCreatedByInAndIdNot(
                    normalizedCity, normalizedAddress, globalCreators, id);
            if (globalExists) {
                log.warn("Organizer attempted to update venue to duplicate a global venue at [{}, {}]", normalizedCity, normalizedAddress);
                throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION,
                        "A global venue already exists at this address. Please use the existing venue.");
            }

            boolean myVenueExists = venueRepository.existsByCityIgnoreCaseAndAddressIgnoreCaseAndCreatedByAndIdNot(
                    normalizedCity, normalizedAddress, currentUser.getEmail(), id);
            if (myVenueExists) {
                log.warn("Organizer [{}] attempted to update venue to duplicate own venue at [{}, {}]",
                        currentUser.getEmail(), normalizedCity, normalizedAddress);
                throw new BaseException(MessageType.DATA_INTEGRITY_VIOLATION,
                        "You have already registered a venue at this address.");
            }
        }

        venue.setName(requestDto.getName().trim());
        venue.setCity(normalizedCity);
        venue.setAddress(normalizedAddress);
        venue.setCapacity(requestDto.getCapacity());

        Venue saved = venueRepository.save(venue);
        log.info("Venue updated successfully with id=[{}] name=[{}] city=[{}]", saved.getId(), saved.getName(), saved.getCity());
        return venueMapper.toResponseDto(saved);
    }

    private Set<String> getGlobalCreatorEmails() {
        Set<String> globalCreators = userRepository.findByRole(Role.ADMIN).stream()
                .map(User::getEmail)
                .collect(Collectors.toSet());
        globalCreators.add("SYSTEM");
        globalCreators.add("system");
        return globalCreators;
    }
}
