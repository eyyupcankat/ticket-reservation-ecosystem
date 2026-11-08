package com.eyyupcankat.ticketreservation.user.service;

import com.eyyupcankat.ticketreservation.user.dto.UserCreateRequestDto;
import com.eyyupcankat.ticketreservation.user.dto.UserResponseDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Service contract for User domain operations.
 *
 * <p>OCP (Open/Closed): Bu interface, farklı implementasyonlarla genişletilebilir
 * (örn. MockUserService testlerde, UserServiceImpl production'da).
 * DIP (Dependency Inversion): Controller katmanı bu arayüze bağlanır, concrete sınıfa değil.
 */
public interface UserService {

    /**
     * Yeni bir kullanıcı kaydeder.
     * İş Kuralı: Email benzersizliği kontrolü yapılır. Çakışma durumunda USER_ALREADY_EXISTS fırlatılır.
     *
     * @param requestDto kayıt verilerini içeren DTO
     * @return kayıt edilen kullanıcının response DTO'su
     */
    UserResponseDto createUser(UserCreateRequestDto requestDto);

    /**
     * ID ile kullanıcı getirir.
     * İş Kuralı: Bulunamazsa USER_NOT_FOUND fırlatılır.
     *
     * @param id kullanıcı UUID
     * @return bulunan kullanıcının response DTO'su
     */
    UserResponseDto getUserById(UUID id);

    /**
     * Email ile kullanıcı getirir.
     * İş Kuralı: Bulunamazsa USER_NOT_FOUND fırlatılır.
     *
     * @param email kullanıcı email adresi
     * @return bulunan kullanıcının response DTO'su
     */
    UserResponseDto getUserByEmail(String email);

    /**
     * Tüm aktif kullanıcıları sayfalı olarak listeler.
     *
     * @param pageable sayfa ve sıralama bilgisi
     * @return sayfalı UserResponseDto listesi
     */
    Page<UserResponseDto> getAllUsers(Pageable pageable);

    /**
     * Kullanıcıyı soft-delete yapar.
     * İş Kuralı: Bulunamazsa USER_NOT_FOUND fırlatılır.
     *
     * @param id silinecek kullanıcının UUID'si
     */
    void deleteUser(UUID id);

    /**
     * Kullanıcı hesabını (özellikle organizatör) sistem yöneticisi olarak onaylar (is_verified = true).
     * İş Kuralı: Kullanıcı bulunamazsa USER_NOT_FOUND fırlatılır.
     *
     * @param id onaylanacak kullanıcının UUID'si
     * @return güncellenmiş kullanıcı yanıt DTO'su
     */
    UserResponseDto verifyUser(UUID id);
}

