package com.eyyupcankat.ticketreservation.payment.client;

import com.eyyupcankat.ticketreservation.payment.config.IyzicoMode;
import com.eyyupcankat.ticketreservation.payment.config.IyzicoProperties;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeResult;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundResult;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentGatewayException;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentRejectedException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link IyzicoPaymentClient} sınıfının gerçek HTTP katmanı, {@code IYZWSv2} HMAC-SHA256
 * kimlik doğrulama başlıkları, JSON yanıt ayrıştırma ve ağ/zaman aşımı hata sınıflandırmasını
 * {@link WireMockServer} üzerinde test eden entegrasyon/sözleşme test sınıfıdır.
 *
 * <p><b>Mimari Not:</b>
 * Sabit port çakışmalarını önlemek için her testte dinamik port
 * ({@link WireMockConfiguration#dynamicPort()}) kullanılır ve gerçek {@link IyzicoPaymentClient}
 * örneği bu yerel WireMock adresine yönlendirilir.
 */
@DisplayName("IyzicoPaymentClient - WireMock HTTP Sözleşme ve Hata Sınıflandırma Testleri")
class IyzicoPaymentClientWireMockTest {

    private WireMockServer wireMockServer;
    private IyzicoPaymentClient client;

    @BeforeEach
    void setUp() {
        wireMockServer = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        wireMockServer.start();

        IyzicoProperties properties = new IyzicoProperties();
        properties.setMode(IyzicoMode.LIVE);
        properties.setBaseUrl(wireMockServer.baseUrl());
        properties.setApiKey("sandbox-test-api-key");
        properties.setSecretKey("sandbox-test-secret-key");
        properties.setConnectTimeoutMs(500);
        // Okuma zaman aşımı testinin hızlı tamamlanması için kısa bir süre yapılandırılır.
        properties.setReadTimeoutMs(300);

        client = new IyzicoPaymentClient(properties, new ObjectMapper());
    }

    @AfterEach
    void tearDown() {
        if (wireMockServer != null && wireMockServer.isRunning()) {
            wireMockServer.stop();
        }
    }

    @Test
    @DisplayName("200 OK tahsilat yanıtında paymentTransId ve paymentItemTransId ayrıştırılmalı, IYZWSv2 başlıkları doğrulanmalıdır")
    void shouldParseChargeResponseAndSendIyzwsV2AuthHeaders() {
        // Given
        wireMockServer.stubFor(post(urlEqualTo("/payment/auth"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "success",
                                  "paymentId": "iyz-pay-1001",
                                  "paidPrice": 350.50,
                                  "currency": "TRY",
                                  "itemTransactions": [
                                    {
                                      "paymentTransactionId": "iyz-item-2002"
                                    }
                                  ]
                                }
                                """)));

        PaymentChargeRequest request = createChargeRequest();

        // When
        PaymentChargeResult result = client.charge(request);

        // Then
        assertThat(result.paymentTransId()).isEqualTo("iyz-pay-1001");
        assertThat(result.paymentItemTransId()).isEqualTo("iyz-item-2002");
        assertThat(result.paidAmount()).isEqualByComparingTo(new BigDecimal("350.50"));
        assertThat(result.currency()).isEqualTo("TRY");
        assertThat(result.processedAt()).isNotNull();

        wireMockServer.verify(postRequestedFor(urlEqualTo("/payment/auth"))
                .withHeader(HttpHeaders.AUTHORIZATION, matching("^IYZWSv2 [A-Za-z0-9+/=]+$"))
                .withHeader("x-iyzi-rnd", matching(".+")));
    }

    @Test
    @DisplayName("200 OK iade (refund) ve emanet onayı (approveEscrow) çağrıları başarıyla tamamlanmalıdır")
    void shouldProcessRefundAndApproveEscrowSuccessfully() {
        // Given
        wireMockServer.stubFor(post(urlEqualTo("/payment/refund"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "success",
                                  "paymentId": "iyz-pay-1001",
                                  "paymentTransactionId": "iyz-refund-3003",
                                  "price": 350.50
                                }
                                """)));

        wireMockServer.stubFor(post(urlEqualTo("/payment/iyzipos/item/approve"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "success",
                                  "paymentTransactionId": "iyz-item-2002"
                                }
                                """)));

        PaymentRefundRequest refundRequest = new PaymentRefundRequest(
                "conv-refund-wiremock",
                "iyz-pay-1001",
                "iyz-item-2002",
                new BigDecimal("350.50"),
                "TRY",
                "Event cancelled");

        // When
        PaymentRefundResult refundResult = client.refund(refundRequest);

        // Then
        assertThat(refundResult.refundTransId()).isEqualTo("iyz-refund-3003");
        assertThat(refundResult.paymentTransId()).isEqualTo("iyz-pay-1001");
        assertThat(refundResult.refundedAmount()).isEqualByComparingTo(new BigDecimal("350.50"));
        assertThat(refundResult.processedAt()).isNotNull();

        assertThatCode(() -> client.approveEscrow("iyz-item-2002"))
                .doesNotThrowAnyException();

        wireMockServer.verify(postRequestedFor(urlEqualTo("/payment/refund"))
                .withHeader(HttpHeaders.AUTHORIZATION, matching("^IYZWSv2 .+"))
                .withHeader("x-iyzi-rnd", matching(".+")));

        wireMockServer.verify(postRequestedFor(urlEqualTo("/payment/iyzipos/item/approve"))
                .withHeader(HttpHeaders.AUTHORIZATION, matching("^IYZWSv2 .+"))
                .withHeader("x-iyzi-rnd", matching(".+")));
    }

    @Test
    @DisplayName("Iyzico /payment/refund 'already refunded' (5090 / mesaj) yanıtı hata fırlatmak yerine idempotent başarı dönmelidir")
    void shouldReturnIdempotentSuccessWhenIyzicoReportsAlreadyRefunded() {
        // Given - Iyzico retry sırasında "already refunded" iş reddi döndürür
        wireMockServer.stubFor(post(urlEqualTo("/payment/refund"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "failure",
                                  "errorCode": "5090",
                                  "errorMessage": "Payment transaction has already been refunded"
                                }
                                """)));

        PaymentRefundRequest refundRequest = new PaymentRefundRequest(
                "refund-retry-conv-1",
                "iyz-pay-9090",
                "iyz-item-9090",
                new BigDecimal("250.00"),
                "TRY",
                "USER_REQUESTED");

        // When
        PaymentRefundResult result = client.refund(refundRequest);

        // Then: PaymentRejectedException fırlatılmamalı, idempotent PaymentRefundResult dönmeli
        assertThat(result).isNotNull();
        assertThat(result.refundTransId()).isEqualTo("already-refunded-iyz-pay-9090");
        assertThat(result.paymentTransId()).isEqualTo("iyz-pay-9090");
        assertThat(result.refundedAmount()).isEqualByComparingTo(new BigDecimal("250.00"));
        assertThat(result.processedAt()).isNotNull();
    }

    @Test
    @DisplayName("HTTP 400 / 402 kart reddi yanıtları PaymentGatewayException değil PaymentRejectedException fırlatmalıdır")
    void shouldThrowPaymentRejectedExceptionOn400And402CardDeclined() {
        // Given - HTTP 402 Payment Required
        wireMockServer.stubFor(post(urlEqualTo("/payment/auth"))
                .willReturn(aResponse()
                        .withStatus(402)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "failure",
                                  "errorCode": "10051",
                                  "errorMessage": "Insufficient funds"
                                }
                                """)));

        // When & Then
        assertThatThrownBy(() -> client.charge(createChargeRequest()))
                .isInstanceOf(PaymentRejectedException.class)
                .isNotInstanceOf(PaymentGatewayException.class)
                .hasMessageContaining("Insufficient funds")
                .satisfies(ex -> assertThat(((PaymentRejectedException) ex).getErrorCode()).isEqualTo("10051"));

        // Given - HTTP 400 Bad Request
        wireMockServer.stubFor(post(urlEqualTo("/payment/auth"))
                .willReturn(aResponse()
                        .withStatus(400)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "failure",
                                  "errorCode": "10054",
                                  "errorMessage": "Expired card"
                                }
                                """)));

        // When & Then
        assertThatThrownBy(() -> client.charge(createChargeRequest()))
                .isInstanceOf(PaymentRejectedException.class)
                .isNotInstanceOf(PaymentGatewayException.class)
                .satisfies(ex -> assertThat(((PaymentRejectedException) ex).getErrorCode()).isEqualTo("10054"));
    }

    @Test
    @DisplayName("HTTP 500 ve 503 sunucu hataları geçici altyapı hatası olarak PaymentGatewayException fırlatmalıdır")
    void shouldThrowPaymentGatewayExceptionOn500And503ServerError() {
        // Given - HTTP 500
        wireMockServer.stubFor(post(urlEqualTo("/payment/auth"))
                .willReturn(aResponse()
                        .withStatus(500)
                        .withBody("Internal Server Error")));

        // When & Then
        assertThatThrownBy(() -> client.charge(createChargeRequest()))
                .isInstanceOf(PaymentGatewayException.class)
                .hasMessageContaining("500");

        // Given - HTTP 503
        wireMockServer.stubFor(post(urlEqualTo("/payment/auth"))
                .willReturn(aResponse()
                        .withStatus(503)
                        .withBody("Service Unavailable")));

        // When & Then
        assertThatThrownBy(() -> client.charge(createChargeRequest()))
                .isInstanceOf(PaymentGatewayException.class)
                .hasMessageContaining("503");
    }

    @Test
    @DisplayName("Yanıt süresi readTimeoutMs değerini aştığında soket zaman aşımı PaymentGatewayException fırlatmalıdır")
    void shouldThrowPaymentGatewayExceptionOnReadTimeout() {
        // Given - WireMock gecikmesi (800ms) > istemci readTimeoutMs (300ms)
        wireMockServer.stubFor(post(urlEqualTo("/payment/auth"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withFixedDelay(800)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "success",
                                  "paymentId": "iyz-late-1",
                                  "itemTransactions": [{"paymentTransactionId": "iyz-late-item-1"}]
                                }
                                """)));

        // When & Then
        assertThatThrownBy(() -> client.charge(createChargeRequest()))
                .isInstanceOf(PaymentGatewayException.class);
    }

    private PaymentChargeRequest createChargeRequest() {
        return new PaymentChargeRequest(
                "conv-wiremock-1",
                UUID.randomUUID(),
                UUID.randomUUID(),
                new BigDecimal("350.50"),
                "TRY",
                "tok_card_wiremock",
                "sub-merchant-key-1",
                new BigDecimal("315.00"));
    }
}
