package com.eyyupcankat.ticketreservation.common.security.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

/**
 * CustomUserDetailsService için izole Mockito Birim Testleri.
 */
@ExtendWith(MockitoExtension.class)
class CustomUserDetailsServiceTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private CustomUserDetailsService userDetailsService;

    @Test
    @DisplayName("Kullanıcı veritabanında bulunduğunda UserDetails nesnesi ROLE_ ön ekiyle başarıyla yüklenmeli")
    void shouldLoadUserByUsernameSuccessfully() {
        String email = "john.doe@example.com";
        User user = User.builder()
                .email(email)
                .password("$2a$12$hashedPasswordExample")
                .role(Role.USER)
                .isVerified(true)
                .build();
        user.setId(UUID.randomUUID());

        given(userRepository.findByEmailIgnoreCase(email)).willReturn(Optional.of(user));

        UserDetails userDetails = userDetailsService.loadUserByUsername(email);

        assertThat(userDetails).isNotNull();
        assertThat(userDetails.getUsername()).isEqualTo(email);
        assertThat(userDetails.getPassword()).isEqualTo("$2a$12$hashedPasswordExample");
        assertThat(userDetails.getAuthorities()).hasSize(1);
        assertThat(userDetails.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_USER");
        assertThat(userDetails.isAccountNonExpired()).isTrue();
        assertThat(userDetails.isAccountNonLocked()).isTrue();
        assertThat(userDetails.isCredentialsNonExpired()).isTrue();
        assertThat(userDetails.isEnabled()).isTrue();

        verify(userRepository).findByEmailIgnoreCase(email);
    }

    @Test
    @DisplayName("Organizatör rolündeki kullanıcı ROLE_ORGANIZER yetkisiyle yüklenmeli")
    void shouldLoadOrganizerWithRoleSuccessfully() {
        String email = "organizer@example.com";
        User user = User.builder()
                .email(email)
                .password("$2a$12$hashedPasswordExample")
                .role(Role.ORGANIZER)
                .isVerified(false)
                .build();
        user.setId(UUID.randomUUID());

        given(userRepository.findByEmailIgnoreCase(email)).willReturn(Optional.of(user));

        UserDetails userDetails = userDetailsService.loadUserByUsername(email);

        assertThat(userDetails).isNotNull();
        assertThat(userDetails.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_ORGANIZER");

        verify(userRepository).findByEmailIgnoreCase(email);
    }

    @Test
    @DisplayName("Kullanıcı veritabanında bulunamadığında BaseException(USER_NOT_FOUND) fırlatılmalı (Fail-Secure)")
    void shouldThrowBaseExceptionWhenUserNotFound() {
        String email = "unknown@example.com";
        given(userRepository.findByEmailIgnoreCase(email)).willReturn(Optional.empty());

        assertThatThrownBy(() -> userDetailsService.loadUserByUsername(email))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.USER_NOT_FOUND);

        verify(userRepository).findByEmailIgnoreCase(email);
    }

    @Test
    @DisplayName("Kullanıcının rolü null ise BaseException(AUTHENTICATION_ROLE_NOT_FOUND) fırlatılmalı (Fail-Secure)")
    void shouldThrowBaseExceptionWhenUserRoleIsNull() {
        String email = "norole@example.com";
        User user = User.builder()
                .email(email)
                .password("$2a$12$hashedPasswordExample")
                .role(null)
                .isVerified(true)
                .build();
        user.setId(UUID.randomUUID());

        given(userRepository.findByEmailIgnoreCase(email)).willReturn(Optional.of(user));

        assertThatThrownBy(() -> userDetailsService.loadUserByUsername(email))
                .isInstanceOf(BaseException.class)
                .extracting("messageType")
                .isEqualTo(MessageType.AUTHENTICATION_ROLE_NOT_FOUND);

        verify(userRepository).findByEmailIgnoreCase(email);
    }

    @Test
    @DisplayName("Kullanıcı hesabı askıya alınmışsa (isSuspended=true) accountLocked ve disabled olarak yüklenmeli")
    void shouldLoadSuspendedUserAsLockedAndDisabled() {
        String email = "suspended@example.com";
        User user = User.builder()
                .email(email)
                .password("$2a$12$hashedPasswordExample")
                .role(Role.USER)
                .isVerified(true)
                .isSuspended(true)
                .build();
        user.setId(UUID.randomUUID());

        given(userRepository.findByEmailIgnoreCase(email)).willReturn(Optional.of(user));

        UserDetails userDetails = userDetailsService.loadUserByUsername(email);

        assertThat(userDetails).isNotNull();
        assertThat(userDetails.isAccountNonLocked()).isFalse();
        assertThat(userDetails.isEnabled()).isFalse();

        verify(userRepository).findByEmailIgnoreCase(email);
    }
}

