package com.eyyupcankat.ticketreservation.common.auditing;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * {@link AuditorAwareImpl} sınıfının birim testleri (Unit Tests).
 *
 * <p>Spring Security SecurityContext entegrasyonunu, denetçi ayrımını ve fail-secure
 * kurallarını izole olarak test eder:
 * <ul>
 *   <li>Oturum açmış kullanıcı durumunda e-posta adresinin çözülmesi.</li>
 *   <li>Anonim (AnonymousAuthenticationToken) oturumlarda dış istek ayrımı için "anonymous" dönmesi.</li>
 *   <li>Boş veya null SecurityContext senaryosunda dahili görevler için "system" dönmesi.</li>
 *   <li>Doğrulanmamış (unauthenticated) kimlik durumunda fail-secure BaseException(UNAUTHORIZED) fırlatılması.</li>
 *   <li>Boş veya salt boşluktan (whitespace) oluşan kullanıcı adlarında fail-secure BaseException(INVALID_TOKEN) fırlatılması.</li>
 * </ul>
 */
@DisplayName("AuditorAwareImpl Unit Tests")
class AuditorAwareImplTest {

    private AuditorAwareImpl auditorAware;

    @BeforeEach
    void setUp() {
        auditorAware = new AuditorAwareImpl();
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Should return authenticated user email when user is logged in")
    void getCurrentAuditor_WhenAuthenticatedUser_ShouldReturnUserEmail() {
        // Arrange
        String expectedEmail = "organizer@ticket.com";
        UserDetails userDetails = User.withUsername(expectedEmail)
                .password("password123")
                .roles("ORGANIZER")
                .build();
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                userDetails, null, userDetails.getAuthorities());

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);

        // Act
        Optional<String> auditor = auditorAware.getCurrentAuditor();

        // Assert
        assertThat(auditor).isPresent();
        assertThat(auditor.get()).isEqualTo(expectedEmail);
    }

    @Test
    @DisplayName("Should return 'anonymous' when authentication is AnonymousAuthenticationToken")
    void getCurrentAuditor_WhenAnonymousAuthentication_ShouldReturnAnonymous() {
        // Arrange
        AnonymousAuthenticationToken anonymousToken = new AnonymousAuthenticationToken(
                "anonymousKey",
                "anonymousUser",
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(anonymousToken);
        SecurityContextHolder.setContext(context);

        // Act
        Optional<String> auditor = auditorAware.getCurrentAuditor();

        // Assert
        assertThat(auditor).isPresent();
        assertThat(auditor.get()).isEqualTo(AuditorAwareImpl.ANONYMOUS_AUDITOR);
    }

    @Test
    @DisplayName("Should return 'system' when SecurityContext is empty (null authentication for internal tasks)")
    void getCurrentAuditor_WhenSecurityContextEmpty_ShouldReturnSystem() {
        // Arrange
        SecurityContextHolder.clearContext();

        // Act
        Optional<String> auditor = auditorAware.getCurrentAuditor();

        // Assert
        assertThat(auditor).isPresent();
        assertThat(auditor.get()).isEqualTo(AuditorAwareImpl.SYSTEM_AUDITOR);
    }

    @Test
    @DisplayName("Should throw BaseException(UNAUTHORIZED) when authentication is not authenticated (fail-secure)")
    void getCurrentAuditor_WhenNotAuthenticated_ShouldThrowBaseException() {
        // Arrange
        Authentication authentication = mock(Authentication.class);
        given(authentication.isAuthenticated()).willReturn(false);

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);

        // Act & Assert
        assertThatThrownBy(() -> auditorAware.getCurrentAuditor())
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> {
                    BaseException baseException = (BaseException) ex;
                    assertThat(baseException.getMessageType()).isEqualTo(MessageType.UNAUTHORIZED);
                });
    }

    @Test
    @DisplayName("Should throw BaseException(INVALID_TOKEN) when username is null or blank whitespace (fail-secure)")
    void getCurrentAuditor_WhenUsernameIsBlank_ShouldThrowBaseException() {
        // Arrange
        Authentication authentication = mock(Authentication.class);
        given(authentication.isAuthenticated()).willReturn(true);
        given(authentication.getName()).willReturn("   ");

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);

        // Act & Assert
        assertThatThrownBy(() -> auditorAware.getCurrentAuditor())
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> {
                    BaseException baseException = (BaseException) ex;
                    assertThat(baseException.getMessageType()).isEqualTo(MessageType.INVALID_TOKEN);
                });
    }
}
