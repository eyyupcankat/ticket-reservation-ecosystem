package com.eyyupcankat.ticketreservation.payment.client;

import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeResult;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundResult;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentGatewayException;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentRejectedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link MockPaymentClient} yerel ödeme istemcisinin başarılı akışlarını ve
 * deterministik hata tetikleyicilerini ({@code FAIL_DECLINED}, {@code FAIL_GATEWAY})
 * doğrulayan birim test sınıfıdır.
 *
 * <p><b>Test Kapsamı:</b>
 * <ul>
 *   <li>Tahsilat ({@code charge}), iade ({@code refund}) ve emanet onayı ({@code approveEscrow})
 *       başarılı (happy path) senaryoları.</li>
 *   <li>{@code FAIL_DECLINED} tetikleyicisiyle {@link PaymentRejectedException} fırlatılması.</li>
 *   <li>{@code FAIL_GATEWAY} tetikleyicisiyle {@link PaymentGatewayException} fırlatılması.</li>
 * </ul>
 */
@DisplayName("MockPaymentClient - Yerel Ödeme İstemcisi ve Deterministik Tetikleyici Testleri")
class MockPaymentClientTest {

    private MockPaymentClient mockPaymentClient;

    @BeforeEach
    void setUp() {
        mockPaymentClient = new MockPaymentClient();
    }

    @Test
    @DisplayName("Geçerli kart token'ı ile tahsilat (charge) başarılı sonuç döndürmelidir")
    void shouldChargeSuccessfullyOnHappyPath() {
        // Given
        PaymentChargeRequest request = createChargeRequest("tok_valid_card_123");

        // When
        PaymentChargeResult result = mockPaymentClient.charge(request);

        // Then
        assertThat(result).isNotNull();
        assertThat(result.paymentTransId()).startsWith("mock-pay-");
        assertThat(result.paymentItemTransId()).startsWith("mock-item-");
        assertThat(result.paidAmount()).isEqualByComparingTo(new BigDecimal("250.00"));
        assertThat(result.currency()).isEqualTo("TRY");
        assertThat(result.processedAt()).isNotNull();
    }

    @Test
    @DisplayName("Geçerli işlem kimliği ile iade (refund) başarılı sonuç döndürmelidir")
    void shouldRefundSuccessfullyOnHappyPath() {
        // Given
        PaymentRefundRequest request = new PaymentRefundRequest(
                "conv-refund-1",
                "mock-pay-12345",
                "mock-item-12345",
                new BigDecimal("250.00"),
                "TRY",
                "Event cancelled");

        // When
        PaymentRefundResult result = mockPaymentClient.refund(request);

        // Then
        assertThat(result).isNotNull();
        assertThat(result.refundTransId()).startsWith("mock-refund-");
        assertThat(result.paymentTransId()).isEqualTo("mock-pay-12345");
        assertThat(result.refundedAmount()).isEqualByComparingTo(new BigDecimal("250.00"));
        assertThat(result.processedAt()).isNotNull();
    }

    @Test
    @DisplayName("Geçerli kalem işlem kimliği ile emanet onayı (approveEscrow) hatasız tamamlanmalıdır")
    void shouldApproveEscrowSuccessfullyOnHappyPath() {
        assertThatCode(() -> mockPaymentClient.approveEscrow("mock-item-98765"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("cardToken FAIL_DECLINED olduğunda PaymentRejectedException fırlatmalıdır")
    void shouldThrowPaymentRejectedExceptionWhenChargeTriggeredWithFailDeclined() {
        // Given
        PaymentChargeRequest request = createChargeRequest(MockPaymentClient.TRIGGER_FAIL_DECLINED);

        // When & Then
        assertThatThrownBy(() -> mockPaymentClient.charge(request))
                .isInstanceOf(PaymentRejectedException.class)
                .satisfies(ex -> {
                    PaymentRejectedException rejected = (PaymentRejectedException) ex;
                    assertThat(rejected.getErrorCode()).isEqualTo("MOCK_DECLINED");
                });
    }

    @Test
    @DisplayName("cardToken FAIL_GATEWAY olduğunda PaymentGatewayException fırlatmalıdır")
    void shouldThrowPaymentGatewayExceptionWhenChargeTriggeredWithFailGateway() {
        // Given
        PaymentChargeRequest request = createChargeRequest(MockPaymentClient.TRIGGER_FAIL_GATEWAY);

        // When & Then
        assertThatThrownBy(() -> mockPaymentClient.charge(request))
                .isInstanceOf(PaymentGatewayException.class);
    }

    @Test
    @DisplayName("İade işlem kimliği FAIL_DECLINED veya FAIL_GATEWAY ile başladığında ilgili istisnaları fırlatmalıdır")
    void shouldThrowExpectedExceptionsOnRefundDeterministicTriggers() {
        // Given
        PaymentRefundRequest declinedRequest = new PaymentRefundRequest(
                "conv-refund-declined",
                "FAIL_DECLINED-001",
                "mock-item-1",
                new BigDecimal("100.00"),
                "TRY",
                "Customer request");

        PaymentRefundRequest gatewayErrorRequest = new PaymentRefundRequest(
                "conv-refund-gateway",
                "FAIL_GATEWAY-001",
                "mock-item-2",
                new BigDecimal("100.00"),
                "TRY",
                "Customer request");

        // When & Then
        assertThatThrownBy(() -> mockPaymentClient.refund(declinedRequest))
                .isInstanceOf(PaymentRejectedException.class);

        assertThatThrownBy(() -> mockPaymentClient.refund(gatewayErrorRequest))
                .isInstanceOf(PaymentGatewayException.class);
    }

    @Test
    @DisplayName("Emanet onayı işlem kimliği FAIL_GATEWAY ile başladığında PaymentGatewayException fırlatmalıdır")
    void shouldThrowPaymentGatewayExceptionWhenApproveEscrowTriggeredWithFailGateway() {
        assertThatThrownBy(() -> mockPaymentClient.approveEscrow("FAIL_GATEWAY-item-1"))
                .isInstanceOf(PaymentGatewayException.class);
    }

    private PaymentChargeRequest createChargeRequest(String cardToken) {
        return new PaymentChargeRequest(
                "conv-charge-1",
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal("250.00"),
                "TRY",
                cardToken,
                "sub-merchant-key-1",
                new BigDecimal("225.00"));
    }
}
