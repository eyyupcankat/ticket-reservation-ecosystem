package com.eyyupcankat.ticketreservation.payment.client;

import com.eyyupcankat.ticketreservation.payment.config.IyzicoMode;
import com.eyyupcankat.ticketreservation.payment.config.IyzicoProperties;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantCreateCommand;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantCreateResult;
import com.eyyupcankat.ticketreservation.payment.enums.SubMerchantType;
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

import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link IyzicoSubMerchantClient} sınıfının {@code POST /onboarding/submerchant} uç noktasına
 * yönelik gerçek HTTP katmanı, {@code IYZWSv2} HMAC-SHA256 başlıkları ve hata sınıflandırmasını
 * {@link WireMockServer} üzerinde test eden sözleşme test sınıfıdır.
 */
@DisplayName("IyzicoSubMerchantClient - WireMock HTTP Sözleşme ve Hata Sınıflandırma Testleri")
class IyzicoSubMerchantClientWireMockTest {

    private static final String SUB_MERCHANT_URI = "/onboarding/submerchant";

    private WireMockServer wireMockServer;
    private IyzicoSubMerchantClient client;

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
        properties.setReadTimeoutMs(300);

        client = new IyzicoSubMerchantClient(properties, new ObjectMapper());
    }

    @AfterEach
    void tearDown() {
        if (wireMockServer != null && wireMockServer.isRunning()) {
            wireMockServer.stop();
        }
    }

    @Test
    @DisplayName("200 OK yanıtında subMerchantKey ayrıştırılmalı ve IYZWSv2 HMAC başlıkları doğrulanmalıdır")
    void shouldCreateSubMerchantOn200SuccessAndSendIyzwsV2Headers() {
        // Given
        wireMockServer.stubFor(post(urlEqualTo(SUB_MERCHANT_URI))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "success",
                                  "subMerchantKey": "iyz-sub-wiremock-1001"
                                }
                                """)));

        SubMerchantCreateCommand command = createCommand();

        // When
        SubMerchantCreateResult result = client.createSubMerchant(command);

        // Then
        assertThat(result.subMerchantKey()).isEqualTo("iyz-sub-wiremock-1001");
        assertThat(result.processedAt()).isNotNull();

        wireMockServer.verify(postRequestedFor(urlEqualTo(SUB_MERCHANT_URI))
                .withHeader(HttpHeaders.AUTHORIZATION, matching("^IYZWSv2 [A-Za-z0-9+/=]+$"))
                .withHeader("x-iyzi-rnd", matching(".+")));
    }

    @Test
    @DisplayName("HTTP 400 ve status=failure yanıtları PaymentRejectedException fırlatmalıdır")
    void shouldThrowPaymentRejectedExceptionOn400AndFailureStatus() {
        // Given - HTTP 400 Bad Request
        wireMockServer.stubFor(post(urlEqualTo(SUB_MERCHANT_URI))
                .willReturn(aResponse()
                        .withStatus(400)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "failure",
                                  "errorCode": "5091",
                                  "errorMessage": "Invalid IBAN or identity number"
                                }
                                """)));

        // When & Then
        assertThatThrownBy(() -> client.createSubMerchant(createCommand()))
                .isInstanceOf(PaymentRejectedException.class)
                .isNotInstanceOf(PaymentGatewayException.class)
                .hasMessageContaining("Invalid IBAN or identity number")
                .satisfies(ex -> assertThat(((PaymentRejectedException) ex).getErrorCode()).isEqualTo("5091"));

        // Given - HTTP 200 ancak status=failure
        wireMockServer.stubFor(post(urlEqualTo(SUB_MERCHANT_URI))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "failure",
                                  "errorCode": "5092",
                                  "errorMessage": "Sub-merchant already exists on Iyzico"
                                }
                                """)));

        // When & Then
        assertThatThrownBy(() -> client.createSubMerchant(createCommand()))
                .isInstanceOf(PaymentRejectedException.class)
                .isNotInstanceOf(PaymentGatewayException.class)
                .satisfies(ex -> assertThat(((PaymentRejectedException) ex).getErrorCode()).isEqualTo("5092"));
    }

    @Test
    @DisplayName("HTTP 500 sunucu hatası ve okuma zaman aşımı PaymentGatewayException fırlatmalıdır")
    void shouldThrowPaymentGatewayExceptionOn500AndTimeout() {
        // Given - HTTP 500 Internal Server Error
        wireMockServer.stubFor(post(urlEqualTo(SUB_MERCHANT_URI))
                .willReturn(aResponse()
                        .withStatus(500)
                        .withBody("Internal Server Error")));

        // When & Then
        assertThatThrownBy(() -> client.createSubMerchant(createCommand()))
                .isInstanceOf(PaymentGatewayException.class)
                .hasMessageContaining("500");

        // Given - Okuma zaman aşımı (800ms > 300ms readTimeoutMs)
        wireMockServer.stubFor(post(urlEqualTo(SUB_MERCHANT_URI))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withFixedDelay(800)
                        .withHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .withBody("""
                                {
                                  "status": "success",
                                  "subMerchantKey": "iyz-late-sub-1"
                                }
                                """)));

        // When & Then
        assertThatThrownBy(() -> client.createSubMerchant(createCommand()))
                .isInstanceOf(PaymentGatewayException.class);
    }

    private SubMerchantCreateCommand createCommand() {
        return new SubMerchantCreateCommand(
                "conv-sub-wiremock-1",
                UUID.randomUUID().toString(),
                SubMerchantType.PERSONAL,
                "TR330006100519786457841326",
                "10000000146",
                null,
                "Ahmet Yilmaz",
                "Besiktas Mah. No:10 Istanbul",
                null,
                "organizer@test.com",
                "+905551112233");
    }
}
