package com.eyyupcankat.ticketreservation.common.exception;

import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.redisson.client.RedisException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final String HOST_NAME;

    static {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            host = "UNKNOWN";
        }
        HOST_NAME = host;
    }

    @ExceptionHandler(BaseException.class)
    public ResponseEntity<ApiError<String>> handleBaseException(BaseException ex, HttpServletRequest request) {
        MessageType messageType = ex.getMessageType();
        log.warn("Business exception [{}] on path [{}]: {}", messageType.name(), request.getRequestURI(),
                ex.getMessage());

        ApiError<String> error = buildApiError(
                messageType.getHttpStatus().value(),
                messageType.getCode(),
                ex.getErrorMessage().getFormattedMessage(),
                request.getRequestURI());
        return ResponseEntity.status(messageType.getHttpStatus()).body(error);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError<Map<String, List<String>>>> handleValidationException(
            MethodArgumentNotValidException ex, HttpServletRequest request) {

        Map<String, List<String>> validationErrors = new HashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            validationErrors
                    .computeIfAbsent(fieldError.getField(), k -> new ArrayList<>())
                    .add(fieldError.getDefaultMessage());
        }

        log.warn("Validation failed on path [{}]: {}", request.getRequestURI(), validationErrors);

        ApiError<Map<String, List<String>>> error = buildApiError(
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.name(),
                validationErrors,
                request.getRequestURI());
        return ResponseEntity.badRequest().body(error);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError<String>> handleHttpMessageNotReadableException(
            HttpMessageNotReadableException ex, HttpServletRequest request) {

        String detailMessage = "Malformed JSON request";
        Throwable cause = ex.getCause();

        if (cause instanceof InvalidFormatException ife) {
            String fieldPath = ife.getPath().isEmpty() ? "unknown"
                    : String.valueOf(ife.getPath().get(0).getFieldName());
            detailMessage = String.format("Invalid value '%s' for field '%s'. Expected target type: %s",
                    ife.getValue(), fieldPath, ife.getTargetType().getSimpleName());
        } else if (cause instanceof MismatchedInputException mie) {
            String fieldPath = mie.getPath().isEmpty() ? "unknown"
                    : String.valueOf(mie.getPath().get(0).getFieldName());
            detailMessage = String.format("Mismatched input for field '%s'. Expected target type: %s",
                    fieldPath, mie.getTargetType().getSimpleName());
        }

        log.warn("Malformed JSON on path [{}]: {}", request.getRequestURI(), detailMessage);

        ApiError<String> error = buildApiError(
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.name(),
                detailMessage,
                request.getRequestURI());
        return ResponseEntity.badRequest().body(error);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError<String>> handleDataIntegrityViolationException(
            DataIntegrityViolationException ex, HttpServletRequest request) {

        MessageType messageType = MessageType.DATA_INTEGRITY_VIOLATION;
        String specificCause = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage()
                : ex.getMessage();
        String message = String.format(messageType.getMessage(), specificCause);

        log.warn("Data integrity violation on path [{}]: {}", request.getRequestURI(), specificCause);

        ApiError<String> error = buildApiError(
                messageType.getHttpStatus().value(),
                messageType.getCode(),
                message,
                request.getRequestURI());
        return ResponseEntity.status(messageType.getHttpStatus()).body(error);
    }

    /**
     * Veritabanı seviyesinde Optimistic Locking (@Version) çakışmalarını yakalar.
     *
     * <p>Hem Spring'in {@link ObjectOptimisticLockingFailureException} sarmalayıcısını hem de
     * doğrudan JPA {@link OptimisticLockException} istisnasını tek merkezden
     * {@link MessageType#CONCURRENCY_OPTIMISTIC_LOCK} (4004, HTTP 409 Conflict) yanıtına dönüştürür.
     */
    @ExceptionHandler({ObjectOptimisticLockingFailureException.class, OptimisticLockException.class})
    public ResponseEntity<ApiError<String>> handleOptimisticLockException(
            Exception ex, HttpServletRequest request) {

        MessageType messageType = MessageType.CONCURRENCY_OPTIMISTIC_LOCK;
        String resourceName = "resource";
        if (ex instanceof ObjectOptimisticLockingFailureException oolfe && oolfe.getPersistentClassName() != null) {
            resourceName = oolfe.getPersistentClassName();
        }
        String message = String.format(messageType.getMessage(), resourceName);

        log.warn("Optimistic lock conflict on path [{}] for entity [{}]: {}", request.getRequestURI(), resourceName,
                ex.getMessage());

        ApiError<String> error = buildApiError(
                messageType.getHttpStatus().value(),
                messageType.getCode(),
                message,
                request.getRequestURI());
        return ResponseEntity.status(messageType.getHttpStatus()).body(error);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError<String>> handleTypeMismatchException(
            MethodArgumentTypeMismatchException ex, HttpServletRequest request) {

        String requiredType = ex.getRequiredType() != null ? ex.getRequiredType().getSimpleName() : "unknown";
        String message = String.format("Parameter '%s' should be of type '%s'", ex.getName(), requiredType);

        log.warn("Type mismatch on path [{}]: {}", request.getRequestURI(), message);

        ApiError<String> error = buildApiError(
                HttpStatus.BAD_REQUEST.value(),
                HttpStatus.BAD_REQUEST.name(),
                message,
                request.getRequestURI());
        return ResponseEntity.badRequest().body(error);
    }

    /**
     * Spring Security yetkilendirme (RBAC / @PreAuthorize) ihlallerini yakalar (403 Forbidden).
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError<String>> handleAccessDeniedException(
            AccessDeniedException ex, HttpServletRequest request) {

        log.warn("Access denied on path [{}]: {}", request.getRequestURI(), ex.getMessage());

        MessageType messageType = MessageType.ACCESS_DENIED;
        ApiError<String> error = buildApiError(
                messageType.getHttpStatus().value(),
                messageType.getCode(),
                messageType.getMessage(),
                request.getRequestURI());
        return ResponseEntity.status(messageType.getHttpStatus()).body(error);
    }

    /**
     * Spring Security kimlik doğrulama hatalarını yakalar (401 Unauthorized).
     */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiError<String>> handleAuthenticationException(
            AuthenticationException ex, HttpServletRequest request) {

        log.warn("Authentication failed on path [{}]: {}", request.getRequestURI(), ex.getMessage());

        MessageType messageType = MessageType.UNAUTHORIZED;
        ApiError<String> error = buildApiError(
                messageType.getHttpStatus().value(),
                messageType.getCode(),
                messageType.getMessage(),
                request.getRequestURI());
        return ResponseEntity.status(messageType.getHttpStatus()).body(error);
    }

    /**
     * Redis altyapı kesintilerinde veya bağlantı zaman aşımlarında fırlatılan {@link RedisException}
     * istisnalarını yakalar ve standart {@code ApiError} formatında HTTP 503 Service Unavailable döner.
     *
     * <p><b>Mimari Tasarım (Fail-Closed Kesinti Politikası):</b>
     * Dağıtık kilit ({@code DistributedLockService}), idempotency ({@code IdempotencyAspect}),
     * hız sınırlandırma ({@code RateLimitFilter}) ve token kara liste ({@code TokenBlacklistService})
     * gibi güvenlik ve eşzamanlılık açısından kritik katmanlarda Redis kesintisi sessizce yutulmaz
     * (Fail-Open uygulanmaz). Aksi halde çift rezervasyon (double-booking), iptal edilmiş JWT ile
     * yetkisiz erişim (zombie token) veya brute-force saldırılarına karşı korumasızlık oluşur.
     * Bu nedenle istek güvenli biçimde reddedilerek istemciye geçici altyapı kesintisini belirten
     * {@link MessageType#SERVICE_UNAVAILABLE} ({@code 1021}, HTTP 503) yanıtı iletilir.
     *
     * @param ex      Redisson istemcisinden yükselen Redis altyapı istisnası
     * @param request Hatanın oluştuğu HTTP isteği
     * @return HTTP 503 durum kodu ve standart {@link ApiError} gövdesi içeren yanıt
     */
    @ExceptionHandler(RedisException.class)
    public ResponseEntity<ApiError<String>> handleRedisException(
            RedisException ex, HttpServletRequest request) {

        log.error("Redis infrastructure error on path [{}]: {}", request.getRequestURI(), ex.getMessage(), ex);

        MessageType messageType = MessageType.SERVICE_UNAVAILABLE;
        ApiError<String> error = buildApiError(
                messageType.getHttpStatus().value(),
                messageType.getCode(),
                messageType.getMessage(),
                request.getRequestURI());
        return ResponseEntity.status(messageType.getHttpStatus()).body(error);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError<String>> handleGeneralException(
            Exception ex, HttpServletRequest request) {

        log.error("Unhandled exception of type [{}] on path [{}]: {}",
                ex.getClass().getName(), request.getRequestURI(), ex.getMessage(), ex);

        MessageType messageType = MessageType.GENERAL_EXCEPTION;
        ApiError<String> error = buildApiError(
                messageType.getHttpStatus().value(),
                messageType.getCode(),
                messageType.getMessage(),
                request.getRequestURI());
        return ResponseEntity.status(messageType.getHttpStatus()).body(error);
    }

    private <T> ApiError<T> buildApiError(Integer status, String errorCode, T message, String path) {
        return ApiError.<T>builder()
                .status(status)
                .errorCode(errorCode)
                .message(message)
                .path(path)
                .timestamp(LocalDateTime.now())
                .hostName(HOST_NAME)
                .build();
    }
}
