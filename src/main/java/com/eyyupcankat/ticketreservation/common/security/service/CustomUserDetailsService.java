package com.eyyupcankat.ticketreservation.common.security.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;

/**
 * Spring Security kimlik doğrulama mimarisinde veritabanı ile güvenlik katmanı
 * arasındaki köprüyü kuran kurumsal {@link UserDetailsService} uygulaması.
 *
 * <p><b>Mimarideki Yeri ve Görevi:</b>
 * <ul>
 *   <li>Spring Security, bir kullanıcının kimliğini doğrulamak veya JWT filtresinde gelen e-postanın
 *       veritabanındaki karşılığını çözümlemek için {@link UserDetailsService#loadUserByUsername(String)} metodunu çağırır.</li>
 *   <li>Bu servis, {@link UserRepository} üzerinden kullanıcının e-posta adresini (büyük/küçük harf duyarsız - IgnoreCase)
 *       sorgular ve Spring Security'nin anlayacağı {@link UserDetails} nesnesine dönüştürür.</li>
 *   <li><b>Özel Hata Yönetimi & Fail-Secure:</b> AGENTS.md kuralları gereği varsayılan/standart istisnalar
 *       kullanılmaz. Kullanıcı bulunamadığında {@link MessageType#USER_NOT_FOUND}, rolü tanımlanmamışsa
 *       {@link MessageType#AUTHENTICATION_ROLE_NOT_FOUND} ile doğrudan ekosistemin ortak
 *       {@link BaseException} sınıfı fırlatılır. Böylece tüm hatalar standart {@code ApiError} şemasıyla karşılanır.</li>
 *   <li><b>Rol Ataması:</b> Kullanıcının sistemdeki rolü ({@code USER, ORGANIZER, ADMIN}),
 *       Spring Security'nin rol bazlı yetkilendirme (RBAC) standardına uygun olarak
 *       {@code "ROLE_"} ön ekiyle (örnek: {@code ROLE_USER}) yetkilere eklenir.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    /**
     * Verilen e-posta adresiyle eşleşen kullanıcıyı veritabanından sorgular ve
     * Spring Security {@link UserDetails} nesnesi olarak döner.
     *
     * @param email Kullanıcının giriş veya token e-posta adresi (Subject)
     * @return Spring Security kimlik ve yetki nesnesi
     * @throws BaseException Kullanıcı bulunamazsa (USER_NOT_FOUND) veya rolü eksikse (AUTHENTICATION_ROLE_NOT_FOUND)
     */
    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        log.debug("Loading UserDetails from database for email: [{}]", email);

        User user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> {
                    log.warn("Authentication failed: User with email [{}] not found", email);
                    return new BaseException(MessageType.USER_NOT_FOUND, "email", email);
                });

        if (user.getRole() == null) {
            log.error("Security violation: User [{}] has no assigned role", email);
            throw new BaseException(MessageType.AUTHENTICATION_ROLE_NOT_FOUND);
        }

        SimpleGrantedAuthority authority = new SimpleGrantedAuthority("ROLE_" + user.getRole().name());

        return org.springframework.security.core.userdetails.User.builder()
                .username(user.getEmail())
                .password(user.getPassword())
                .authorities(Collections.singletonList(authority))
                .accountExpired(false)
                .accountLocked(user.isSuspended())
                .credentialsExpired(false)
                .disabled(user.isSuspended())
                .build();
    }
}

