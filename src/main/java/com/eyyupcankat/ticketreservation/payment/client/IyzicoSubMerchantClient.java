package com.eyyupcankat.ticketreservation.payment.client;

import com.eyyupcankat.ticketreservation.payment.config.IyzicoProperties;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantCreateCommand;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantCreateResult;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentGatewayException;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentRejectedException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Iyzico Pazaryeri (Marketplace) alt üye işyeri kayıt uç noktası ({@code POST /onboarding/submerchant})
 * ile canlı/sandbox HTTP haberleşmesini yürüten istemcidir.
 *
 * <p><b>Mimarideki Rolü ve Güvenlik:</b>
 * <ul>
 *   <li><b>DIP &amp; OCP:</b> {@link SubMerchantClient} arayüzünün gerçek HTTP implementasyonudur;
 *       yalnızca {@code iyzico.mode=live} iken aktifleşir.</li>
 *   <li><b>IYZWSv2 HMAC-SHA256:</b> Her istek {@code x-iyzi-rnd} rastgele anahtarı ve istek gövdesi
 *       üzerinden HMAC-SHA256 ile imzalanır.</li>
 *   <li><b>KVKK Gizliliği:</b> İstek gövdesindeki TCKN, VKN ve IBAN değerleri hiçbir koşulda
 *       loglanmaz.</li>
 *   <li><b>Hata Sınıflandırması:</b> 4xx/iş kuralı redleri {@link PaymentRejectedException},
 *       5xx/ağ/zaman aşımı hataları ise {@link PaymentGatewayException} olarak fırlatılır.</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "iyzico.mode", havingValue = "live")
public class IyzicoSubMerchantClient implements SubMerchantClient {

    private static final String SUB_MERCHANT_URI = "/onboarding/submerchant";
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String IYZI_RANDOM_HEADER = "x-iyzi-rnd";
    private static final String AUTH_PREFIX = "IYZWSv2 ";
    private static final String DEFAULT_CURRENCY = "TRY";

    private final IyzicoProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    /**
     * Yapılandırılmış bağlantı/okuma zaman aşımları ve taban URL ile
     * {@link IyzicoSubMerchantClient} örneği oluşturur.
     *
     * @param properties   Iyzico taban URL, API anahtarları ve zaman aşımı yapılandırması
     * @param objectMapper JSON serileştirme ve ayrıştırma için Jackson {@link ObjectMapper}
     */
    public IyzicoSubMerchantClient(IyzicoProperties properties, ObjectMapper objectMapper) {
        this.properties = Objects.requireNonNull(properties, "IyzicoProperties must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "ObjectMapper must not be null");

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()));
        requestFactory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));

        this.restClient = RestClient.builder()
                .baseUrl(properties.getBaseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    /**
     * Iyzico {@code POST /onboarding/submerchant} uç noktasına imzalı HTTP POST isteği göndererek
     * organizatör için alt üye işyeri oluşturur.
     *
     * @param command Alt üye işyeri KYC ve hesap bilgilerini içeren komut nesnesi
     * @return Iyzico tarafından döndürülen {@code subMerchantKey} değerini içeren sonuç
     * @throws PaymentRejectedException HTTP 4xx veya Iyzico {@code status=failure} yanıtında
     * @throws PaymentGatewayException  HTTP 5xx, zaman aşımı, bağlantı hatası veya eksik yanıtta
     */
    @Override
    public SubMerchantCreateResult createSubMerchant(SubMerchantCreateCommand command) {
        Objects.requireNonNull(command, "SubMerchantCreateCommand must not be null");

        Map<String, Object> payload = buildPayload(command);
        JsonNode root = postToIyzico(payload);

        String subMerchantKey = firstNonBlank(root.path("subMerchantKey").asText(null));
        if (subMerchantKey == null) {
            throw new PaymentGatewayException(
                    "Iyzico sub-merchant response is missing required subMerchantKey");
        }

        log.info("[IYZICO] Sub-merchant onboarding succeeded: conversationId={}, externalId={}, type={}, subMerchantKey={}",
                command.conversationId(),
                command.subMerchantExternalId(),
                command.subMerchantType(),
                subMerchantKey);

        return new SubMerchantCreateResult(subMerchantKey, Instant.now());
    }

    private Map<String, Object> buildPayload(SubMerchantCreateCommand command) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("locale", "tr");
        payload.put("conversationId", command.conversationId());
        payload.put("subMerchantExternalId", command.subMerchantExternalId());
        payload.put("subMerchantType", command.subMerchantType().name());
        payload.put("address", command.address());
        payload.put("iban", command.iban());
        payload.put("currency", DEFAULT_CURRENCY);
        payload.put("contactName", command.contactName());
        payload.put("name", firstNonBlank(command.companyName(), command.contactName()));

        if (isNonBlank(command.email())) {
            payload.put("email", command.email());
        }
        if (isNonBlank(command.gsmNumber())) {
            payload.put("gsmNumber", command.gsmNumber());
        }
        if (isNonBlank(command.tckn())) {
            payload.put("identityNumber", command.tckn());
        }
        if (isNonBlank(command.vkn())) {
            payload.put("taxNumber", command.vkn());
        }
        if (isNonBlank(command.companyName())) {
            payload.put("legalCompanyTitle", command.companyName());
        }
        return payload;
    }

    private JsonNode postToIyzico(Map<String, Object> payload) {
        String requestBody;
        try {
            requestBody = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new PaymentGatewayException("Failed to serialize Iyzico sub-merchant request payload", ex);
        }

        String randomKey = UUID.randomUUID().toString();
        String authorizationHeader = buildAuthorizationHeader(randomKey, requestBody);

        String responseBody;
        try {
            responseBody = restClient.post()
                    .uri(SUB_MERCHANT_URI)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, authorizationHeader)
                    .header(IYZI_RANDOM_HEADER, randomKey)
                    .body(requestBody)
                    .retrieve()
                    .body(String.class);
        } catch (HttpClientErrorException ex) {
            throw mapClientErrorToRejectedException(ex);
        } catch (HttpServerErrorException ex) {
            throw new PaymentGatewayException(
                    "Iyzico gateway returned HTTP " + ex.getStatusCode().value() + " for " + SUB_MERCHANT_URI, ex);
        } catch (ResourceAccessException ex) {
            throw new PaymentGatewayException(
                    "Iyzico gateway connection or timeout failure for " + SUB_MERCHANT_URI + ": " + ex.getMessage(),
                    ex);
        } catch (RestClientException ex) {
            throw new PaymentGatewayException(
                    "Unexpected HTTP client error communicating with Iyzico gateway for " + SUB_MERCHANT_URI, ex);
        }

        if (responseBody == null || responseBody.isBlank()) {
            throw new PaymentGatewayException(
                    "Empty response body received from Iyzico gateway for " + SUB_MERCHANT_URI);
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(responseBody);
        } catch (JsonProcessingException ex) {
            throw new PaymentGatewayException(
                    "Failed to parse Iyzico JSON response for " + SUB_MERCHANT_URI, ex);
        }

        String status = root.path("status").asText("");
        if ("failure".equalsIgnoreCase(status)) {
            String errorCode = firstNonBlank(root.path("errorCode").asText(null), "IYZICO_FAILURE");
            String errorMessage = firstNonBlank(
                    root.path("errorMessage").asText(null),
                    "Sub-merchant onboarding rejected by Iyzico gateway");
            throw new PaymentRejectedException(errorCode, errorMessage);
        }

        if (!"success".equalsIgnoreCase(status)) {
            throw new PaymentGatewayException(
                    "Unexpected Iyzico response status '" + status + "' for " + SUB_MERCHANT_URI);
        }

        return root;
    }

    private String buildAuthorizationHeader(String randomKey, String requestBody) {
        String dataToSign = randomKey + SUB_MERCHANT_URI + requestBody;
        String signatureHex = computeHmacSha256Hex(properties.getSecretKey(), dataToSign);
        String authParams = "apiKey:" + properties.getApiKey()
                + "&randomKey:" + randomKey
                + "&signature:" + signatureHex;
        String encoded = Base64.getEncoder().encodeToString(authParams.getBytes(StandardCharsets.UTF_8));
        return AUTH_PREFIX + encoded;
    }

    private String computeHmacSha256Hex(String secretKey, String data) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            SecretKeySpec keySpec = new SecretKeySpec(
                    secretKey.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);
            mac.init(keySpec);
            byte[] rawHmac = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(rawHmac);
        } catch (GeneralSecurityException ex) {
            throw new PaymentGatewayException("Failed to compute IYZWSv2 HMAC-SHA256 signature", ex);
        }
    }

    private PaymentRejectedException mapClientErrorToRejectedException(HttpClientErrorException ex) {
        String defaultCode = "HTTP_" + ex.getStatusCode().value();
        String defaultMessage = "Sub-merchant onboarding rejected by gateway with HTTP " + ex.getStatusCode().value();

        String body = ex.getResponseBodyAsString();
        if (body != null && !body.isBlank()) {
            try {
                JsonNode errorNode = objectMapper.readTree(body);
                String errorCode = firstNonBlank(errorNode.path("errorCode").asText(null), defaultCode);
                String errorMessage = firstNonBlank(
                        errorNode.path("errorMessage").asText(null),
                        errorNode.path("message").asText(null),
                        defaultMessage);
                return new PaymentRejectedException(errorCode, errorMessage);
            } catch (JsonProcessingException ignored) {
                // Hata yanıtı geçerli JSON değilse HTTP durum kodu ile fail-secure istisna döndürülür.
            }
        }
        return new PaymentRejectedException(defaultCode, defaultMessage);
    }

    private boolean isNonBlank(String value) {
        return value != null && !value.isBlank();
    }

    private String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (isNonBlank(candidate)) {
                return candidate;
            }
        }
        return null;
    }
}
