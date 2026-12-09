package com.eyyupcankat.ticketreservation.payment.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.payment.client.PaymentClient;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeResult;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundRequest;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentGatewayException;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentRejectedException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link PaymentServiceImpl} servisinin programatik Resilience4j {@link CircuitBreaker} ve
 * {@link Retry} davranışlarını ve fail-secure hata haritalamalarını doğrulayan birim test sınıfıdır.
 *
 * <p><b>Mimari Not:</b>
 * Spring bağlamı (ApplicationContext) ayağa kaldırılmadan gerçek programatik {@link CircuitBreaker}
 * ve {@link Retry} örnekleri (hızlı test yürütmesi için {@code waitDuration = 10ms}) oluşturulur.
 * Böylece {@code Retry(CircuitBreaker(call))} dekoratör sırasının tüm kenar durumları milisaniyeler
 * içinde deterministik olarak doğrulanır.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("PaymentServiceImpl - Programatik Resilience4j (Retry & CircuitBreaker) Testleri")
class PaymentServiceResilienceTest {

    @Mock
    private PaymentClient paymentClient;

    private CircuitBreaker circuitBreaker;
    private Retry retry;
    private PaymentServiceImpl paymentService;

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

        circuitBreaker = CircuitBreaker.of("iyzicoPaymentTest", cbConfig);
        retry = Retry.of("iyzicoPaymentTest", retryConfig);
        paymentService = new PaymentServiceImpl(paymentClient, circuitBreaker, retry);
    }

    @Test
    @DisplayName("Geçici PaymentGatewayException durumunda 3 kez denemeli ve 3. denemede başarılı olmalıdır")
    void shouldRetryThreeTimesOnTransientGatewayExceptionAndSucceedOnThirdAttempt() {
        // Given
        PaymentChargeRequest request = createValidChargeRequest();
        PaymentChargeResult expectedResult = new PaymentChargeResult(
                "iyz-pay-ok",
                "iyz-item-ok",
                request.amount(),
                request.currency(),
                Instant.now());

        when(paymentClient.charge(request))
                .thenThrow(new PaymentGatewayException("Temporary 503 #1"))
                .thenThrow(new PaymentGatewayException("Temporary 503 #2"))
                .thenReturn(expectedResult);

        // When
        PaymentChargeResult actualResult = paymentService.charge(request);

        // Then
        assertThat(actualResult).isEqualTo(expectedResult);
        verify(paymentClient, times(3)).charge(request);
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    @DisplayName("Kalıcı PaymentRejectedException yeniden denenmemeli ve BaseException(PAYMENT_REJECTED) fırlatmalıdır")
    void shouldNotRetryOnPaymentRejectedExceptionAndMapToPaymentRejected() {
        // Given
        PaymentChargeRequest request = createValidChargeRequest();
        when(paymentClient.charge(request))
                .thenThrow(new PaymentRejectedException("10051", "Insufficient funds"));

        // When & Then
        assertThatThrownBy(() -> paymentService.charge(request))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> {
                    BaseException baseEx = (BaseException) ex;
                    assertThat(baseEx.getMessageType()).isEqualTo(MessageType.PAYMENT_REJECTED);
                    assertThat(baseEx.getMessage()).contains("Insufficient funds");
                });

        // Kart reddi yeniden denenmemeli ve devre kesicinin hata sayacına eklenmemelidir.
        verify(paymentClient, times(1)).charge(request);
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(circuitBreaker.getMetrics().getNumberOfFailedCalls()).isZero();
    }

    @Test
    @DisplayName("Tekrarlanan PaymentGatewayException devre kesiciyi OPEN yapmalı ve sonraki çağrılar PaymentClient'a ulaşmadan kısa devre olmalıdır")
    void shouldTripCircuitBreakerToOpenAndShortCircuitSubsequentCalls() {
        // Given
        PaymentChargeRequest request = createValidChargeRequest();
        when(paymentClient.charge(any(PaymentChargeRequest.class)))
                .thenThrow(new PaymentGatewayException("Gateway down"));

        // 1. çağrı -> 3 deneme başarısız (CB toplam 3 hata)
        assertThatThrownBy(() -> paymentService.charge(request))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.PAYMENT_GATEWAY_UNAVAILABLE));

        // 2. çağrı -> 4. ve 5. deneme başarısız -> minimumNumberOfCalls=5 dolup %100 hata ile CB OPEN olur;
        // 3. deneme CallNotPermittedException alıp Retry tarafından yok sayılır.
        assertThatThrownBy(() -> paymentService.charge(request))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.PAYMENT_GATEWAY_UNAVAILABLE));

        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        verify(paymentClient, times(5)).charge(request);

        // When - Devre OPEN iken yeni bir ödeme isteği gönderildiğinde PaymentClient hiç çağrılmamalıdır.
        clearInvocations(paymentClient);

        assertThatThrownBy(() -> paymentService.charge(request))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.PAYMENT_GATEWAY_UNAVAILABLE));

        // Then
        verifyNoInteractions(paymentClient);
    }

    @Test
    @DisplayName("İade (refund) sırasında ağ geçidi hatası BaseException(REFUND_GATEWAY_UNAVAILABLE) olarak dönmelidir")
    void shouldMapRefundGatewayFailureToRefundGatewayUnavailable() {
        // Given
        PaymentRefundRequest request = new PaymentRefundRequest(
                "conv-refund-fail",
                "iyz-pay-1001",
                "iyz-item-2002",
                new BigDecimal("150.00"),
                "TRY",
                "Event cancelled");

        when(paymentClient.refund(request))
                .thenThrow(new PaymentGatewayException("Refund gateway timeout"));

        // When & Then
        assertThatThrownBy(() -> paymentService.refund(request))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.REFUND_GATEWAY_UNAVAILABLE));

        verify(paymentClient, times(3)).refund(request);
    }

    @Test
    @DisplayName("Geçersiz/null istek veya pozitif olmayan tutar PaymentClient çağrılmadan BaseException(INVALID_PAYMENT_REQUEST) fırlatmalıdır")
    void shouldRejectInvalidOrNonPositiveRequestsFailSecureWithoutCallingClient() {
        // Null charge request
        assertThatThrownBy(() -> paymentService.charge(null))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.INVALID_PAYMENT_REQUEST));

        // Zero amount charge request
        PaymentChargeRequest zeroAmountRequest = new PaymentChargeRequest(
                "conv-zero",
                UUID.randomUUID(),
                UUID.randomUUID(),
                BigDecimal.ZERO,
                "TRY",
                "tok_valid",
                null,
                null);

        assertThatThrownBy(() -> paymentService.charge(zeroAmountRequest))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.INVALID_PAYMENT_REQUEST));

        // Negative amount refund request
        PaymentRefundRequest negativeRefundRequest = new PaymentRefundRequest(
                "conv-neg-refund",
                "iyz-pay-1",
                "iyz-item-1",
                new BigDecimal("-10.00"),
                "TRY",
                "Invalid");

        assertThatThrownBy(() -> paymentService.refund(negativeRefundRequest))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.INVALID_PAYMENT_REQUEST));

        // Blank escrow item id
        assertThatThrownBy(() -> paymentService.approveEscrow("   "))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.INVALID_PAYMENT_REQUEST));

        verifyNoInteractions(paymentClient);
    }

    private PaymentChargeRequest createValidChargeRequest() {
        return new PaymentChargeRequest(
                "conv-resilience-1",
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal("200.00"),
                "TRY",
                "tok_valid_card",
                "sub-merchant-key-1",
                new BigDecimal("180.00"));
    }
}
