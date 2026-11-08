package com.eyyupcankat.ticketreservation.user.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.user.dto.UserCreateRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserResponseDto;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.mapper.UserMapper;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * UserService'in production implementasyonu.
 *
 * <p>SRP (Single Responsibility): Bu sınıf yalnızca User iş mantığından sorumludur.
 * Repository erişimi, mapping, validation ayrı katmanlarda yönetilir.
 *
 * <p>DIP (Dependency Inversion): UserRepository ve UserMapper inject edilirken
 * concrete sınıfları değil Spring proxy'lerini alır.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final UserMapper userMapper;

    /**
     * Yeni kullanıcı oluşturur.
     *
     * <p>İş Kuralları:
     * 1. Email case-insensitive benzersiz olmak zorundadır (USER_ALREADY_EXISTS).
     * 2. Rol ataması DTO'dan değil mapper'dan gelir → Privilege Escalation önlenir.
     * 3. Şifre bu aşamada plain-text kaydedilir; Aşama 3'te BCrypt ile hash'lenecek.
     *
     * @param requestDto kayıt payload'ı
     * @return kayıt edilen kullanıcının DTO'su
     */
    @Override
    @Transactional
    public UserResponseDto createUser(UserCreateRequestDto requestDto) {
        // İş Kuralı 1: Email benzersizliği kontrolü
        if (userRepository.existsByEmailIgnoreCase(requestDto.getEmail())) {
            throw new BaseException(MessageType.USER_ALREADY_EXISTS, "email", requestDto.getEmail());
        }
        // Mapping: DTO → Entity (rol UserMapper'da sabit USER olarak atanır)
        User userToSave = userMapper.toEntity(requestDto);

        User savedUser = userRepository.save(userToSave);
        log.info("New user registered with id=[{}] email=[{}]", savedUser.getId(), savedUser.getEmail());

        return userMapper.toResponseDto(savedUser);
    }

    /**
     * ID ile kullanıcıyı getirir.
     *
     * <p>@SQLRestriction sayesinde is_deleted=true olan kayıtlar otomatik filtreler,
     * dolayısıyla soft-delete edilmiş kullanıcılar bulunamaz ve USER_NOT_FOUND fırlatılır.
     */
    @Override
    @Transactional(readOnly = true)
    public UserResponseDto getUserById(UUID id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.USER_NOT_FOUND, "id", id.toString()));
        return userMapper.toResponseDto(user);
    }

    /**
     * Email ile kullanıcıyı getirir.
     *
     * <p>Case-insensitive arama ile farklı büyük/küçük harf kombinasyonlarında
     * aynı email'e sahip kullanıcılar bulunur.
     */
    @Override
    @Transactional(readOnly = true)
    public UserResponseDto getUserByEmail(String email) {
        User user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new BaseException(MessageType.USER_NOT_FOUND, "email", email));
        return userMapper.toResponseDto(user);
    }

    /**
     * Tüm aktif kullanıcıları sayfalı getirir.
     *
     * <p>readOnly=true: Spring, bu transaction için dirty-checking'i devre dışı bırakır
     * → DB snapshot'ı tutulur, flush yapılmaz → Performans kazancı.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<UserResponseDto> getAllUsers(Pageable pageable) {
        return userRepository.findAll(pageable)
                .map(userMapper::toResponseDto);
    }

    /**
     * Kullanıcıyı soft-delete yapar.
     *
     * <p>JPA'nın repository.delete() çağrısı, @SQLDelete anotasyonu sayesinde
     * "UPDATE users SET is_deleted = true WHERE id = ?" sorgusuna dönüştürülür.
     * Fiziksel silme yapılmaz, FK ilişkileri korunur.
     */
    @Override
    @Transactional
    public void deleteUser(UUID id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.USER_NOT_FOUND, "id", id.toString()));
        userRepository.delete(user);
        log.info("User soft-deleted with id=[{}]", id);
    }

    /**
     * Kullanıcı hesabını doğrular (is_verified = true).
     *
     * <p><b>Mimarideki Rolü ve Neden Var?</b>
     * Organizatörler platforma kaydolduklarında varsayılan olarak doğrulanmamış (is_verified=false) başlarlar.
     * Bu durum onların etkinlik oluşturmasını engellemez (güven rozeti & filtreleme mantığı).
     * Sistem yöneticisi (ADMIN) inceleme sonucunda bu metot üzerinden organizatörün hesabına resmi onay rozeti verir.
     *
     * <p><b>İş Akışı ve Hata Yönetimi:</b>
     * 1. ID ile kullanıcı sorgulanır; bulunamazsa {@link MessageType#USER_NOT_FOUND} fırlatılır.
     * 2. Kullanıcının {@code isVerified} alanı {@code true} yapılır.
     * 3. Veritabanına kaydedilir ve {@code UserResponseDto} olarak dönülür.
     *
     * @param id onaylanacak kullanıcının UUID değeri
     * @return güncellenmiş ve onaylanmış kullanıcı DTO'su
     */
    @Override
    @Transactional
    public UserResponseDto verifyUser(UUID id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new BaseException(MessageType.USER_NOT_FOUND, "id", id.toString()));

        user.setVerified(true);
        User savedUser = userRepository.save(user);
        log.info("User verified successfully with id=[{}] email=[{}] role=[{}]", id, savedUser.getEmail(), savedUser.getRole());
        return userMapper.toResponseDto(savedUser);
    }
}

