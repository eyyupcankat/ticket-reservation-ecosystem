package com.eyyupcankat.ticketreservation.payment.client;

import com.eyyupcankat.ticketreservation.payment.config.IyzicoProperties;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeResult;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundResult;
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
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Iyzico ödeme ağ geçidi (Payment Gateway) ile canlı/sandbox HTTP haberleşmesini yöneten istemci.
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * <ul>
 *   <li><b>DIP &amp; OCP Uyumu:</b> {@link PaymentClient} arayüzünün gerçek HTTP implementasyonudur.
 *       Yalnızca {@code iyzico.mode=live} olarak yapılandırıldığında Spring konteynerine kaydedilir.</li>
 *   <li><b>IYZWSv2 HMAC-SHA256 Kimlik Doğrulaması:</b> Her istek için rastgele anahtar ({@code x-iyzi-rnd})
 *       ve istek gövdesiyle kriptografik imza üretir; böylece API anahtarları açık metin olarak taşınmaz
 *       ve istek bütünlüğü (tamper-resistance) garanti altına alınır.</li>
 *   <li><b>Hata Ayrıştırması (Transient vs. Permanent):</b> Resilience4j devre kesici ve tekrar deneme
 *       politikalarının doğru karar verebilmesi için 4xx/iş kuralı redlerini {@link PaymentRejectedException},
 *       5xx/ağ/zaman aşımı hatalarını ise {@link PaymentGatewayException} olarak sınıflandırır.</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "iyzico.mode", havingValue = "live")
public class IyzicoPaymentClient implements PaymentClient {

    private static final String CHARGE_URI = "/payment/auth";
    private static final String REFUND_URI = "/payment/refund";
    private static final String ESCROW_APPROVE_URI = "/payment/iyzipos/item/approve";

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String IYZI_RANDOM_HEADER = "x-iyzi-rnd";
    private static final String AUTH_PREFIX = "IYZWSv2 ";

    private final IyzicoProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    /**
     * Yapılandırılmış zaman aşımları ve taban URL ile {@link IyzicoPaymentClient} örneği oluşturur.
     *
     * <p>Bağlantı ({@code connectTimeoutMs}) ve okuma ({@code readTimeoutMs}) zaman aşımları
     * {@link SimpleClientHttpRequestFactory} üzerinden uygulanarak ağ askıda kalmalarının (hang)
     * iş parçacığı havuzunu tüketmesi engellenir.
     *
     * @param properties   Iyzico bağlantı URL'si, API anahtarları ve zaman aşımı ayarları
     * @param objectMapper JSON serileştirme ve yanıt ayrıştırma için Jackson {@link ObjectMapper}
     */
    public IyzicoPaymentClient(IyzicoProperties properties, ObjectMapper objectMapper) {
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
     * Iyzico {@code POST /payment/auth} uç noktasına ödeme tahsilat isteği gönderir.
     *
     * <p>İstek gövdesini JSON'a serileştirir, {@code IYZWSv2} HMAC-SHA256 imzasını hesaplar ve yanıtı
     * doğrular. Yanıt gövdesinde zorunlu işlem kimlikleri eksikse fail-secure olarak
     * {@link PaymentGatewayException} fırlatır.
     *
     * @param request Tahsilat parametrelerini (tutar, para birimi, kart token'ı, pazaryeri bilgileri) içerir
     * @return Iyzico tarafından üretilen ödeme ve kalem işlem kimliklerini barındıran {@link PaymentChargeResult}
     * @throws PaymentRejectedException Kart reddi, yetersiz bakiye veya 4xx iş kuralı hatası durumunda
     * @throws PaymentGatewayException  HTTP 5xx, bağlantı/zaman aşımı veya geçersiz yanıt gövdesi durumunda
     */
    @Override
    public PaymentChargeResult charge(PaymentChargeRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("locale", "tr");
        payload.put("conversationId", request.conversationId());
        payload.put("price", request.amount());
        payload.put("paidPrice", request.amount());
        payload.put("currency", request.currency());
        payload.put("cardToken", request.cardToken());
        if (request.ticketId() != null) {
            payload.put("ticketId", request.ticketId().toString());
        }
        if (request.buyerId() != null) {
            payload.put("buyerId", request.buyerId().toString());
        }
        if (request.subMerchantKey() != null && !request.subMerchantKey().isBlank()) {
            payload.put("subMerchantKey", request.subMerchantKey());
            payload.put("subMerchantPrice", request.subMerchantPrice());
        }

        JsonNode root = postToIyzico(CHARGE_URI, payload);

        String paymentTransId = firstNonBlank(
                root.path("paymentId").asText(null),
                root.path("paymentTransId").asText(null));

        String itemTransIdFromArray = root.path("itemTransactions").isArray()
                && !root.path("itemTransactions").isEmpty()
                ? root.path("itemTransactions").get(0).path("paymentTransactionId").asText(null)
                : null;

        String paymentItemTransId = firstNonBlank(
                itemTransIdFromArray,
                root.path("paymentTransactionId").asText(null),
                root.path("paymentItemTransId").asText(null));

        if (paymentTransId == null || paymentItemTransId == null) {
            throw new PaymentGatewayException(
                    "Iyzico charge response is missing required transaction identifiers");
        }

        BigDecimal paidAmount = parseBigDecimalOrDefault(root, "paidPrice", request.amount());
        String currency = firstNonBlank(root.path("currency").asText(null), request.currency());

        log.info("[IYZICO] Charge succeeded: conversationId={}, paymentTransId={}, paymentItemTransId={}",
                request.conversationId(), paymentTransId, paymentItemTransId);

        return new PaymentChargeResult(
                paymentTransId,
                paymentItemTransId,
                paidAmount,
                currency,
                Instant.now());
    }

    /**
     * Iyzico {@code POST /payment/refund} uç noktasına iade (refund) isteği gönderir.
     *
     * <p><b>Tekrar Deneme İdempotency Davranışı (Already Refunded):</b>
     * Asenkron Kafka tüketimi (at-least-once delivery) veya ağ zaman aşımı sonrası yeniden deneme
     * sırasında Iyzico ödemeyi önceki çağrıda iade etmiş ancak yanıtı istemciye ulaşmamış olabilir.
     * Bu durumda Iyzico {@code 5090}/{@code 5094} hata kodu veya "already refunded" / "daha önce iade"
     * mesajıyla red döner. {@link #isAlreadyRefunded(PaymentRejectedException)} bu senaryoyu tespit
     * ettiğinde işlemi başarısız saymak yerine deterministik idempotent bir {@link PaymentRefundResult}
     * döndürerek iade koreografisinin takılmasını engeller.
     *
     * @param request İade edilecek işlem kimliği, tutar, para birimi ve gerekçe bilgileri
     * @return İade işlem kimliğini ve tutarını içeren {@link PaymentRefundResult}
     * @throws PaymentRejectedException İade isteği iş kuralları gereği reddedildiğinde (zaten iade
     *                                  edilmiş olma durumu hariç)
     * @throws PaymentGatewayException  Ağ geçidi 5xx döndürdüğünde veya zaman aşımı yaşandığında
     */
    @Override
    public PaymentRefundResult refund(PaymentRefundRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("locale", "tr");
        payload.put("conversationId", request.conversationId());
        payload.put("paymentId", request.paymentTransId());
        if (request.paymentItemTransId() != null && !request.paymentItemTransId().isBlank()) {
            payload.put("paymentTransactionId", request.paymentItemTransId());
        }
        payload.put("price", request.amount());
        payload.put("currency", request.currency());
        if (request.reason() != null && !request.reason().isBlank()) {
            payload.put("reason", request.reason());
        }

        JsonNode root;
        try {
            root = postToIyzico(REFUND_URI, payload);
        } catch (PaymentRejectedException ex) {
            // Yeniden deneme / at-least-once teslimat sırasında Iyzico iadeyi daha önce tamamladıysa
            // hata fırlatmak yerine idempotent başarı sonucu döndürülür.
            if (isAlreadyRefunded(ex)) {
                String idempotentRefundId = "already-refunded-" + request.paymentTransId();
                log.info("[IYZICO] Payment already refunded on gateway (idempotent retry): "
                                + "conversationId={}, paymentTransId={}, errorCode={}",
                        request.conversationId(), request.paymentTransId(), ex.getErrorCode());
                return new PaymentRefundResult(
                        idempotentRefundId,
                        request.paymentTransId(),
                        request.amount(),
                        Instant.now());
            }
            throw ex;
        }

        String refundTransId = firstNonBlank(
                root.path("paymentTransactionId").asText(null),
                root.path("refundTransId").asText(null),
                root.path("paymentId").asText(null));

        if (refundTransId == null) {
            throw new PaymentGatewayException(
                    "Iyzico refund response is missing required refund transaction identifier");
        }

        String paymentTransId = firstNonBlank(
                root.path("paymentId").asText(null),
                request.paymentTransId());
        BigDecimal refundedAmount = parseBigDecimalOrDefault(root, "price", request.amount());

        log.info("[IYZICO] Refund succeeded: conversationId={}, paymentTransId={}, refundTransId={}",
                request.conversationId(), paymentTransId, refundTransId);

        return new PaymentRefundResult(
                refundTransId,
                paymentTransId,
                refundedAmount,
                Instant.now());
    }

    /**
     * Iyzico'dan dönen {@link PaymentRejectedException} hatasının "ödeme zaten iade edilmiş"
     * durumunu temsil edip etmediğini belirler.
     *
     * <p>Hem bilinen Iyzico hata kodlarını ({@code 5090}, {@code 5094}) hem de İngilizce/Türkçe
     * hata mesajı kalıplarını büyük/küçük harf duyarsız olarak kontrol eder.
     *
     * @param ex Iyzico tarafından fırlatılan red istisnası
     * @return Ödeme sağlayıcı tarafında zaten iade edilmişse {@code true}, aksi halde {@code false}
     */
    private boolean isAlreadyRefunded(PaymentRejectedException ex) {
        if (ex == null) {
            return false;
        }
        String errorCode = ex.getErrorCode();
        if ("5090".equals(errorCode) || "5094".equals(errorCode)) {
            return true;
        }
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            return false;
        }
        // Türkçe 'İ' -> 'i' ve İngilizce 'I' -> 'i' dönüşümlerinde yanlış negatif önlemek için her iki locale kontrol edilir.
        String lowerRoot = message.toLowerCase(Locale.ROOT);
        String lowerTr = message.toLowerCase(Locale.forLanguageTag("tr"));
        return lowerRoot.contains("already refunded")
                || lowerRoot.contains("already been refunded")
                || lowerRoot.contains("already_refunded")
                || lowerRoot.contains("daha önce iade")
                || lowerTr.contains("daha önce iade");
    }

    /**
     * Iyzico Pazaryeri Emanet (Escrow) onay uç noktasına ({@code POST /payment/iyzipos/item/approve})
     * istek göndererek etkinlik sonrası organizatör hakedişini serbest bırakır.
     *
     * @param paymentItemTransId Iyzico ödeme kalem işlem kimliği ({@code paymentTransactionId})
     * @throws PaymentRejectedException Emanet onayı Iyzico tarafından iş kuralı gerekçesiyle reddedildiğinde
     * @throws PaymentGatewayException  Ağ geçidi erişilemez veya 5xx hata döndürdüğünde
     */
    @Override
    public void approveEscrow(String paymentItemTransId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("locale", "tr");
        payload.put("paymentTransactionId", paymentItemTransId);

        postToIyzico(ESCROW_APPROVE_URI, payload);
        log.info("[IYZICO] Escrow approval succeeded: paymentItemTransId={}", paymentItemTransId);
    }

    /**
     * Verilen URI yoluna HMAC-SHA256 imzalı HTTP POST isteği gönderir ve JSON yanıtını doğrular.
     *
     * <p><b>Mimari Not:</b> İstek gövdesi önceden {@link ObjectMapper} ile JSON metnine çevrilip
     * ham {@code String} olarak gönderilir ve yanıt da ham {@code String} olarak okunur. Bu yaklaşım
     * iki kritik sorunu çözer: (1) HMAC imzalanan byte dizisinin ağdan gönderilen gövdeyle birebir
     * aynı olmasını garanti eder; (2) Spring Boot 4'ün varsayılan Jackson 3 dönüştürücüleriyle projenin
     * {@code com.fasterxml.jackson} {@link ObjectMapper} bean'i arasında uyumsuzluk oluşmasını engeller.
     */
    private JsonNode postToIyzico(String uriPath, Map<String, Object> payload) {
        String requestBody;
        try {
            requestBody = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new PaymentGatewayException("Failed to serialize Iyzico request payload", ex);
        }

        String randomKey = UUID.randomUUID().toString();
        String authorizationHeader = buildAuthorizationHeader(uriPath, randomKey, requestBody);

        String responseBody;
        try {
            responseBody = restClient.post()
                    .uri(uriPath)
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
                    "Iyzico gateway returned HTTP " + ex.getStatusCode().value() + " for " + uriPath, ex);
        } catch (ResourceAccessException ex) {
            throw new PaymentGatewayException(
                    "Iyzico gateway connection or timeout failure for " + uriPath + ": " + ex.getMessage(), ex);
        } catch (RestClientException ex) {
            throw new PaymentGatewayException(
                    "Unexpected HTTP client error communicating with Iyzico gateway for " + uriPath, ex);
        }

        if (responseBody == null || responseBody.isBlank()) {
            throw new PaymentGatewayException("Empty response body received from Iyzico gateway for " + uriPath);
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(responseBody);
        } catch (JsonProcessingException ex) {
            throw new PaymentGatewayException("Failed to parse Iyzico JSON response for " + uriPath, ex);
        }

        String status = root.path("status").asText("");
        if ("failure".equalsIgnoreCase(status)) {
            String errorCode = firstNonBlank(root.path("errorCode").asText(null), "IYZICO_FAILURE");
            String errorMessage = firstNonBlank(
                    root.path("errorMessage").asText(null),
                    "Payment operation rejected by Iyzico gateway");
            throw new PaymentRejectedException(errorCode, errorMessage);
        }

        if (!"success".equalsIgnoreCase(status)) {
            throw new PaymentGatewayException(
                    "Unexpected Iyzico response status '" + status + "' for " + uriPath);
        }

        return root;
    }

    /**
     * Iyzico {@code IYZWSv2} kimlik doğrulama başlığını üretir.
     *
     * <p>İmza formülü: {@code HMAC-SHA256(secretKey, randomKey + uriPath + requestBody)} -> hex,
     * ardından {@code apiKey:<key>&randomKey:<rnd>&signature:<hex>} metni Base64 ile kodlanır.
     */
    private String buildAuthorizationHeader(String uriPath, String randomKey, String requestBody) {
        String dataToSign = randomKey + uriPath + requestBody;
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
        String defaultMessage = "Payment rejected by gateway with HTTP " + ex.getStatusCode().value();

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

    private BigDecimal parseBigDecimalOrDefault(JsonNode root, String fieldName, BigDecimal fallback) {
        JsonNode node = root.path(fieldName);
        if (node.isNumber()) {
            return node.decimalValue();
        }
        if (node.isTextual() && !node.asText().isBlank()) {
            try {
                return new BigDecimal(node.asText().trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate;
            }
        }
        return null;
    }
}
