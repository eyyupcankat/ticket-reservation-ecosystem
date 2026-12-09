package com.eyyupcankat.ticketreservation.common.idempotency.aspect;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.idempotency.annotation.Idempotent;
import com.eyyupcankat.ticketreservation.common.idempotency.model.IdempotencyRecord;
import com.eyyupcankat.ticketreservation.common.idempotency.model.IdempotencyStatus;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Objects;

/**
 * {@link Idempotent} anotasyonuyla işaretlenmiş finansal ve kritik mutasyon uçlarını
 * çift tıklama (double-click) ve ağ kaynaklı tekrar gönderimlere (replay) karşı koruyan AOP Aspect'i.
 *
 * <p><b>Mimari Tasarım ve Güvenlik Kuralları:</b>
 * <ul>
 *   <li><b>Kullanıcı ve Uç İzolasyonu:</b> Redis anahtarı yalnızca {@code Idempotency-Key} başlığından
 *       değil, {@code idempotency:{userId}:{httpMethod}:{requestUri}:{idempotencyKey}} biçiminde
 *       üretilerek farklı kullanıcıların veya farklı uçların aynı anahtarla çakışması (IDOR) önlenir.</li>
 *   <li><b>Payload Fingerprinting (SHA-256):</b> İstek argümanlarının SHA-256 özeti saklanır; aynı
 *       anahtar farklı bir payload ile tekrar kullanılırsa fail-secure olarak
 *       {@link MessageType#IDEMPOTENCY_PAYLOAD_MISMATCH} fırlatılır.</li>
 *   <li><b>JSON Serileştirme ({@code RBucket<String>} + {@code ObjectMapper}):</b> Controller dönüş DTO'su
 *       {@code GlobalResponseHandler} tarafından sarılmadan önce JSON olarak saklanır ve cache hit
 *       durumunda hedef dönüş tipine deserialize edilir.</li>
 *   <li><b>Defansif Hata Temizliği (Defensive Cleanup):</b> Hedef metot ({@code joinPoint.proceed()})
 *       herhangi bir istisna fırlattığında {@code PROCESSING} kilidi Redis'ten silinir, böylece istemci
 *       hatayı düzeltip aynı anahtarla güvenle yeniden deneyebilir. Temizlik çağrısı ({@code bucket.delete()})
 *       ayrı bir {@code try-catch} bloğu ile sarılarak olası bir Redis kesintisinin asıl iş kuralı
 *       istisnasını maskelemesi engellenir.</li>
 *   <li><b>Çift Yazma Koruması (Dual-Write Protection):</b> Hedef metot başarıyla tamamlandıktan sonra
 *       veritabanı işlemi zaten gerçekleşmiştir. {@code COMPLETED} kaydının Redis'e yazılması ayrı bir
 *       {@code try-catch (Exception)} bloğu ile izole edilir; Redis kesintisi yaşansa bile başarılı yanıt
 *       HTTP 503 olarak maskelenmez ve {@code bucket.delete()} çağrılmaz ({@code PROCESSING} kilidi TTL
 *       sonunda otomatik temizlenir).</li>
 * </ul>
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class IdempotencyAspect {

    public static final String IDEMPOTENCY_HEADER = "Idempotency-Key";
    private static final String KEY_PREFIX = "idempotency:";

    private final RedissonClient redissonClient;
    private final ObjectMapper objectMapper;

    /**
     * {@link Idempotent} ile işaretlenen metot çağrılarını sararak idempotency yaşam döngüsünü yönetir.
     *
     * <p><b>Akış:</b>
     * <ol>
     *   <li>{@code Idempotency-Key} başlığını doğrular ve kullanıcı/uç kapsamlı Redis anahtarını üretir.</li>
     *   <li>{@code setIfAbsent} (atomik SETNX) ile {@code PROCESSING} kilidini almaya çalışır; kilit
     *       alınamazsa mevcut kaydın durumuna göre cache hit döner veya 409/422 hatası fırlatır.</li>
     *   <li>Hedef metodu ({@code joinPoint.proceed()}) çalıştırır. Metot hata fırlatırsa dış
     *       {@code catch} bloğunda {@code PROCESSING} kilidini temizler ve asıl istisnayı korur.</li>
     *   <li>Metot başarıyla dönerse {@code COMPLETED} kaydını izole bir {@code try-catch} içinde
     *       Redis'e yazar. Redis yazımı başarısız olsa dahi başarılı iş sonucu istemciye döndürülür
     *       ve {@code PROCESSING} kilidi silinmez (TTL ile sona erer).</li>
     * </ol>
     *
     * @param joinPoint  kesilen Controller metodu çağrı noktası
     * @param idempotent anotasyon yapılandırması (TTL vb.)
     * @return metot çıktısı veya önbellekten dönen önceki yanıt
     * @throws Throwable hedef metot veya idempotency denetimi hata fırlattığında
     */
    @Around("@annotation(idempotent)")
    public Object enforceIdempotency(ProceedingJoinPoint joinPoint, Idempotent idempotent) throws Throwable {
        HttpServletRequest request = resolveCurrentRequest();
        String idempotencyKey = request.getHeader(IDEMPOTENCY_HEADER);

        if (!StringUtils.hasText(idempotencyKey)) {
            log.warn("Fail-Secure: Missing Idempotency-Key header on [{} {}]",
                    request.getMethod(), request.getRequestURI());
            throw new BaseException(MessageType.IDEMPOTENCY_KEY_REQUIRED);
        }

        String redisKey = buildScopedRedisKey(request, idempotencyKey.trim(), idempotent.key());
        String payloadHash = computePayloadHash(joinPoint.getArgs());
        Duration ttl = Duration.ofMillis(idempotent.expireTimeMs());

        RBucket<String> bucket = redissonClient.getBucket(redisKey);

        IdempotencyRecord processingRecord = IdempotencyRecord.builder()
                .status(IdempotencyStatus.PROCESSING)
                .payloadHash(payloadHash)
                .build();

        // Atomik SETNX (setIfAbsent): Aynı anda iki eşzamanlı istek gelirse yalnızca biri kilidi alır
        boolean acquired = bucket.setIfAbsent(serializeRecord(processingRecord), ttl);

        if (!acquired) {
            return handleExistingRecord(bucket, joinPoint, payloadHash, redisKey);
        }

        try {
            Object result = joinPoint.proceed();

            // Çift Yazma Koruması (Dual-Write Protection):
            // joinPoint.proceed() başarıyla döndüğünde iş mantığı ve veritabanı işlemi artık kesinleşmiştir.
            // COMPLETED kaydını Redis'e yazarken oluşabilecek bir serileştirme veya RedisException hatası,
            // dış catch bloğuna düşmemelidir; aksi halde:
            //   1) Başarılı iş sonucu istemciye HTTP 503 olarak döner (false failure),
            //   2) bucket.delete() çalışarak PROCESSING kilidini siler ve istemcinin retry'ında çift işleme yol açar.
            // Bu nedenle cache yazma adımı izole edilir; hata durumunda uyarı loglanır, PROCESSING kilidi
            // TTL süresi dolana kadar korunur ve başarılı iş sonucu istemciye döndürülür.
            try {
                String responseJson = result != null ? objectMapper.writeValueAsString(result) : null;
                IdempotencyRecord completedRecord = IdempotencyRecord.builder()
                        .status(IdempotencyStatus.COMPLETED)
                        .payloadHash(payloadHash)
                        .responseBodyJson(responseJson)
                        .build();

                bucket.set(serializeRecord(completedRecord), ttl);
                log.debug("Idempotent operation completed and cached under key [{}]", redisKey);
            } catch (Exception cacheEx) {
                log.warn("Idempotent operation succeeded for key [{}], but failed to cache COMPLETED record in Redis. "
                                + "Returning successful result without masking it as 503; PROCESSING key will expire via TTL [{} ms]. Cause: {}",
                        redisKey, ttl.toMillis(), cacheEx.getMessage(), cacheEx);
            }
            return result;
        } catch (Throwable ex) {
            // Defansif Hata Temizliği (Defensive Cleanup):
            // Yalnızca hedef metot (joinPoint.proceed()) bir iş kuralı veya sistem istisnası fırlattığında
            // PROCESSING kilidini temizlemeyi deneriz. Redis kesintisi sırasında bucket.delete() çağrısı
            // ikinci bir istisna fırlatabilir; temizlik hatası asıl iş kuralı istisnasını ASLA maskelememelidir
            // (kayıt TTL süresi dolduğunda zaten otomatik silinecektir).
            try {
                bucket.delete();
                log.debug("Idempotent operation failed; cleared PROCESSING lock for key [{}]", redisKey);
            } catch (Exception cleanupEx) {
                log.warn("Failed to clear PROCESSING idempotency lock for key [{}] after failure (original exception preserved): {}",
                        redisKey, cleanupEx.getMessage(), cleanupEx);
            }
            throw ex;
        }
    }

    private Object handleExistingRecord(
            RBucket<String> bucket,
            ProceedingJoinPoint joinPoint,
            String currentPayloadHash,
            String redisKey) {

        String existingJson = bucket.get();
        if (!StringUtils.hasText(existingJson)) {
            throw new BaseException(MessageType.IDEMPOTENT_REQUEST_IN_PROGRESS);
        }

        IdempotencyRecord existingRecord = deserializeRecord(existingJson);

        if (IdempotencyStatus.PROCESSING.equals(existingRecord.getStatus())) {
            log.warn("Concurrent duplicate request detected while PROCESSING for key [{}]", redisKey);
            throw new BaseException(MessageType.IDEMPOTENT_REQUEST_IN_PROGRESS);
        }

        if (!Objects.equals(existingRecord.getPayloadHash(), currentPayloadHash)) {
            log.warn("Fail-Secure: Payload mismatch for Idempotency-Key [{}]", redisKey);
            throw new BaseException(MessageType.IDEMPOTENCY_PAYLOAD_MISMATCH);
        }

        log.info("Idempotency cache hit (Zero Execution) for key [{}]", redisKey);
        return deserializeResponse(existingRecord.getResponseBodyJson(), joinPoint);
    }

    private HttpServletRequest resolveCurrentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest();
        }
        throw new BaseException(MessageType.IDEMPOTENCY_KEY_REQUIRED);
    }

    private String buildScopedRedisKey(HttpServletRequest request, String idempotencyKey, String customPrefix) {
        String userScope = resolveUserScope();
        String method = request.getMethod();
        String uri = request.getRequestURI();
        if (StringUtils.hasText(customPrefix)) {
            return KEY_PREFIX + customPrefix + ":" + userScope + ":" + method + ":" + uri + ":" + idempotencyKey;
        }
        return KEY_PREFIX + userScope + ":" + method + ":" + uri + ":" + idempotencyKey;
    }

    private String resolveUserScope() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()
                && !(auth instanceof AnonymousAuthenticationToken)
                && StringUtils.hasText(auth.getName())) {
            return auth.getName();
        }
        return "anonymous";
    }

    private String computePayloadHash(Object[] args) {
        try {
            String argsJson = objectMapper.writeValueAsString(args != null ? args : new Object[0]);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashBytes = digest.digest(argsJson.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashBytes);
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Failed to compute idempotency payload hash", e);
        }
    }

    private String serializeRecord(IdempotencyRecord record) {
        try {
            return objectMapper.writeValueAsString(record);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize idempotency record", e);
        }
    }

    private IdempotencyRecord deserializeRecord(String json) {
        try {
            return objectMapper.readValue(json, IdempotencyRecord.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize idempotency record", e);
        }
    }

    private Object deserializeResponse(String responseBodyJson, ProceedingJoinPoint joinPoint) {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Class<?> returnType = signature.getReturnType();
        if (returnType.equals(Void.TYPE) || responseBodyJson == null) {
            return null;
        }
        try {
            return objectMapper.readValue(responseBodyJson, returnType);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize cached idempotent response", e);
        }
    }
}
