package com.eyyupcankat.ticketreservation.payment.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.payment.client.SubMerchantClient;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantCreateCommand;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantCreateResult;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantOnboardingRequestDto;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantResponseDto;
import com.eyyupcankat.ticketreservation.payment.enums.SubMerchantType;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentGatewayException;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentRejectedException;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link SubMerchantServiceImpl} servisinin KYC kayıt akışlarını, KVKK veri maskeleme
 * güvencelerini, yetki/durum kontrollerini ve programatik Resilience4j davranışlarını
 * doğrulayan birim test sınıfıdır.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("SubMerchantServiceImpl - Birim, KVKK ve Resilience4j Testleri")
class SubMerchantServiceTest {

    private static final String ORGANIZER_EMAIL = "organizer@test.com";
    private static final String VALID_TCKN = "10000000146";
    private static final String VALID_VKN = "1234567890";
    private static final String VALID_IBAN = "TR33 0006 1005 1978 6457 8413 26";
    private static final String NORMALIZED_IBAN = "TR330006100519786457841326";

    @Mock
    private UserRepository userRepository;

    @Mock
    private SubMerchantClient subMerchantClient;

    private CircuitBreaker circuitBreaker;
    private Retry retry;
    private SubMerchantServiceImpl subMerchantService;
    private User organizer;

    @BeforeEach
    void setUp() {
        CircuitBreakerConfig cbConfig = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50f)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(3)
                .recordExceptions(PaymentGatewayException.class)
                .ignoreExceptions(PaymentRejectedException.class)
                .build();

        RetryConfig retryConfig = RetryConfig.custom()
                .maxAttempts(3)
                .waitDuration(Duration.ofMillis(10))
                .retryExceptions(PaymentGatewayException.class)
                .ignoreExceptions(PaymentRejectedException.class, CallNotPermittedException.class)
                .build();

        circuitBreaker = CircuitBreaker.of("iyzicoSubMerchantTest", cbConfig);
        retry = Retry.of("iyzicoSubMerchantTest", retryConfig);
        subMerchantService = new SubMerchantServiceImpl(
                userRepository, subMerchantClient, circuitBreaker, retry);

        organizer = User.builder()
                .email(ORGANIZER_EMAIL)
                .password("encoded-pass")
                .role(Role.ORGANIZER)
                .name("Test Organizer")
                .phoneNumber("+905551112233")
                .isVerified(false)
                .isSuspended(false)
                .build();
        organizer.setId(UUID.randomUUID());
    }

    @Test
    @DisplayName("PERSONAL (TCKN) onboarding başarılı olmalı ve KVKK gereği User üzerinde yalnızca maskelenmiş değerler saklanmalıdır")
    void shouldOnboardPersonalSubMerchantWithKvkkMasking() {
        // Given
        SubMerchantOnboardingRequestDto request = new SubMerchantOnboardingRequestDto(
                SubMerchantType.PERSONAL,
                VALID_IBAN,
                VALID_TCKN,
                null,
                "Ahmet Yilmaz",
                "Besiktas Mah. No:10 Istanbul",
                null,
                "kyc@organizer.com",
                "+905551112233");

        when(userRepository.findByEmailIgnoreCase(ORGANIZER_EMAIL)).thenReturn(Optional.of(organizer));
        when(subMerchantClient.createSubMerchant(any(SubMerchantCreateCommand.class)))
                .thenReturn(new SubMerchantCreateResult("iyz-sub-personal-001", Instant.now()));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        // When
        SubMerchantResponseDto response = subMerchantService.onboardSubMerchant(ORGANIZER_EMAIL, request);

        // Then - DTO yanıtı
        assertThat(response.subMerchantKey()).isEqualTo("iyz-sub-personal-001");
        assertThat(response.subMerchantType()).isEqualTo(SubMerchantType.PERSONAL);
        assertThat(response.identityMasked()).isEqualTo("*******0146");
        assertThat(response.ibanMasked()).isEqualTo("TR** **** **** **** **** **** 26");
        assertThat(response.isVerified()).isTrue();

        // Then - Iyzico istemcisine ham ve normalize edilmiş veriler iletilmeli
        ArgumentCaptor<SubMerchantCreateCommand> commandCaptor =
                ArgumentCaptor.forClass(SubMerchantCreateCommand.class);
        verify(subMerchantClient).createSubMerchant(commandCaptor.capture());
        SubMerchantCreateCommand sentCommand = commandCaptor.getValue();
        assertThat(sentCommand.iban()).isEqualTo(NORMALIZED_IBAN);
        assertThat(sentCommand.tckn()).isEqualTo(VALID_TCKN);
        assertThat(sentCommand.vkn()).isNull();

        // Then - KVKK: Veritabanına ham TCKN veya IBAN asla yazılmamalı
        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        User savedUser = userCaptor.getValue();
        assertThat(savedUser.getSubMerchantKey()).isEqualTo("iyz-sub-personal-001");
        assertThat(savedUser.getSubMerchantType()).isEqualTo(SubMerchantType.PERSONAL);
        assertThat(savedUser.getIdentityMasked())
                .isEqualTo("*******0146")
                .doesNotContain(VALID_TCKN);
        assertThat(savedUser.getIbanMasked())
                .isEqualTo("TR** **** **** **** **** **** 26")
                .doesNotContain(NORMALIZED_IBAN);
        assertThat(savedUser.isVerified()).isTrue();
    }

    @Test
    @DisplayName("LIMITED_OR_JOINT_STOCK_COMPANY (VKN) onboarding başarılı olmalı ve maskelenmiş VKN ile IBAN saklanmalıdır")
    void shouldOnboardLimitedCompanySubMerchantWithKvkkMasking() {
        // Given
        SubMerchantOnboardingRequestDto request = new SubMerchantOnboardingRequestDto(
                SubMerchantType.LIMITED_OR_JOINT_STOCK_COMPANY,
                NORMALIZED_IBAN,
                null,
                VALID_VKN,
                "Mehmet Demir",
                "Levent Plaza Kat:5 Istanbul",
                "Bilet Organizasyon A.S.",
                "finance@biletorg.com",
                "+902123334455");

        when(userRepository.findByEmailIgnoreCase(ORGANIZER_EMAIL)).thenReturn(Optional.of(organizer));
        when(subMerchantClient.createSubMerchant(any(SubMerchantCreateCommand.class)))
                .thenReturn(new SubMerchantCreateResult("iyz-sub-company-002", Instant.now()));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        // When
        SubMerchantResponseDto response = subMerchantService.onboardSubMerchant(ORGANIZER_EMAIL, request);

        // Then
        assertThat(response.subMerchantKey()).isEqualTo("iyz-sub-company-002");
        assertThat(response.subMerchantType()).isEqualTo(SubMerchantType.LIMITED_OR_JOINT_STOCK_COMPANY);
        assertThat(response.identityMasked()).isEqualTo("******7890");
        assertThat(response.ibanMasked()).isEqualTo("TR** **** **** **** **** **** 26");
        assertThat(response.isVerified()).isTrue();

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        User savedUser = userCaptor.getValue();
        assertThat(savedUser.getIdentityMasked()).doesNotContain(VALID_VKN);
        assertThat(savedUser.getIbanMasked()).doesNotContain(NORMALIZED_IBAN);
    }

    @Test
    @DisplayName("Zaten subMerchantKey sahibi organizatör için mükerrer kayıt 409 SUB_MERCHANT_ALREADY_REGISTERED fırlatmalıdır")
    void shouldThrow409WhenSubMerchantAlreadyRegistered() {
        // Given
        organizer.setSubMerchantKey("existing-sub-key-999");
        when(userRepository.findByEmailIgnoreCase(ORGANIZER_EMAIL)).thenReturn(Optional.of(organizer));

        SubMerchantOnboardingRequestDto request = createValidPersonalRequest();

        // When & Then
        assertThatThrownBy(() -> subMerchantService.onboardSubMerchant(ORGANIZER_EMAIL, request))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> {
                    BaseException baseEx = (BaseException) ex;
                    assertThat(baseEx.getMessageType()).isEqualTo(MessageType.SUB_MERCHANT_ALREADY_REGISTERED);
                    assertThat(baseEx.getMessageType().getHttpStatus().value()).isEqualTo(409);
                });

        verifyNoInteractions(subMerchantClient);
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("ORGANIZER rolünde olmayan kullanıcı ACCESS_DENIED ile reddedilmelidir")
    void shouldRejectNonOrganizerUser() {
        // Given
        organizer.setRole(Role.USER);
        when(userRepository.findByEmailIgnoreCase(ORGANIZER_EMAIL)).thenReturn(Optional.of(organizer));

        SubMerchantOnboardingRequestDto request = createValidPersonalRequest();

        // When & Then
        assertThatThrownBy(() -> subMerchantService.onboardSubMerchant(ORGANIZER_EMAIL, request))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.ACCESS_DENIED));

        verifyNoInteractions(subMerchantClient);
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Askıya alınmış (suspended) organizatör ACCOUNT_SUSPENDED ile reddedilmelidir")
    void shouldRejectSuspendedOrganizer() {
        // Given
        organizer.setSuspended(true);
        when(userRepository.findByEmailIgnoreCase(ORGANIZER_EMAIL)).thenReturn(Optional.of(organizer));

        SubMerchantOnboardingRequestDto request = createValidPersonalRequest();

        // When & Then
        assertThatThrownBy(() -> subMerchantService.onboardSubMerchant(ORGANIZER_EMAIL, request))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.ACCOUNT_SUSPENDED));

        verifyNoInteractions(subMerchantClient);
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Iyzico iş kuralı reddi (PaymentRejectedException) yeniden denenmemeli, isVerified false kalmalı ve SUB_MERCHANT_VERIFICATION_FAILED fırlatılmalıdır")
    void shouldKeepUnverifiedAndThrowVerificationFailedOnIyzicoRejection() {
        // Given
        when(userRepository.findByEmailIgnoreCase(ORGANIZER_EMAIL)).thenReturn(Optional.of(organizer));
        when(subMerchantClient.createSubMerchant(any(SubMerchantCreateCommand.class)))
                .thenThrow(new PaymentRejectedException("9001", "Identity mismatch with IBAN owner"));

        SubMerchantOnboardingRequestDto request = createValidPersonalRequest();

        // When & Then
        assertThatThrownBy(() -> subMerchantService.onboardSubMerchant(ORGANIZER_EMAIL, request))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> {
                    BaseException baseEx = (BaseException) ex;
                    assertThat(baseEx.getMessageType()).isEqualTo(MessageType.SUB_MERCHANT_VERIFICATION_FAILED);
                    assertThat(baseEx.getMessage()).contains("Identity mismatch with IBAN owner");
                });

        verify(subMerchantClient, times(1)).createSubMerchant(any());
        verify(userRepository, never()).save(any());
        assertThat(organizer.isVerified()).isFalse();
        assertThat(organizer.getSubMerchantKey()).isNull();
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    @DisplayName("Ağ geçidi kesintisi ve OPEN CircuitBreaker durumlarında 503 SUB_MERCHANT_GATEWAY_UNAVAILABLE fırlatılmalıdır")
    void shouldThrow503OnGatewayOutageAndShortCircuitWhenCircuitBreakerOpen() {
        // Given
        when(userRepository.findByEmailIgnoreCase(ORGANIZER_EMAIL)).thenReturn(Optional.of(organizer));
        when(subMerchantClient.createSubMerchant(any(SubMerchantCreateCommand.class)))
                .thenThrow(new PaymentGatewayException("Iyzico KYC timeout"));

        SubMerchantOnboardingRequestDto request = createValidPersonalRequest();

        // 1. çağrı -> 3 deneme başarısız (CB toplam 3 hata)
        assertThatThrownBy(() -> subMerchantService.onboardSubMerchant(ORGANIZER_EMAIL, request))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> {
                    BaseException baseEx = (BaseException) ex;
                    assertThat(baseEx.getMessageType()).isEqualTo(MessageType.SUB_MERCHANT_GATEWAY_UNAVAILABLE);
                    assertThat(baseEx.getMessageType().getHttpStatus().value()).isEqualTo(503);
                });

        // 2. çağrı -> 4. ve 5. denemeler başarısız -> minimumNumberOfCalls=5 dolunca CB OPEN olur
        assertThatThrownBy(() -> subMerchantService.onboardSubMerchant(ORGANIZER_EMAIL, request))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SUB_MERCHANT_GATEWAY_UNAVAILABLE));

        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        verify(subMerchantClient, times(5)).createSubMerchant(any());

        // When - Devre OPEN iken yeni çağrı SubMerchantClient'a ulaşmadan 503 dönmelidir
        clearInvocations(subMerchantClient);

        assertThatThrownBy(() -> subMerchantService.onboardSubMerchant(ORGANIZER_EMAIL, request))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SUB_MERCHANT_GATEWAY_UNAVAILABLE));

        // Then
        verifyNoInteractions(subMerchantClient);
        verify(userRepository, never()).save(any());
        assertThat(organizer.isVerified()).isFalse();
    }

    private SubMerchantOnboardingRequestDto createValidPersonalRequest() {
        return new SubMerchantOnboardingRequestDto(
                SubMerchantType.PERSONAL,
                VALID_IBAN,
                VALID_TCKN,
                null,
                "Ahmet Yilmaz",
                "Besiktas Mah. No:10 Istanbul",
                null,
                "kyc@organizer.com",
                "+905551112233");
    }
}
