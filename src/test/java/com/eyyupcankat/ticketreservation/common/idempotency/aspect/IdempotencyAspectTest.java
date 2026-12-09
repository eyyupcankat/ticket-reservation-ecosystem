package com.eyyupcankat.ticketreservation.common.idempotency.aspect;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.common.idempotency.annotation.Idempotent;
import com.eyyupcankat.ticketreservation.common.idempotency.model.IdempotencyRecord;
import com.eyyupcankat.ticketreservation.common.idempotency.model.IdempotencyStatus;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;
import com.eyyupcankat.ticketreservation.ticket.enums.TicketStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * {@link IdempotencyAspect} için birim testleri.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("IdempotencyAspect Unit Tests")
class IdempotencyAspectTest {

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private ProceedingJoinPoint joinPoint;

    @Mock
    private MethodSignature methodSignature;

    @Mock
    private Idempotent idempotent;

    @Mock
    private RBucket<String> bucket;

    private ObjectMapper objectMapper;
    private IdempotencyAspect aspect;
    private MockHttpServletRequest request;
    private TicketPurchaseRequestDto requestDto;
    private TicketResponseDto responseDto;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        aspect = new IdempotencyAspect(redissonClient, objectMapper);

        request = new MockHttpServletRequest("POST", "/api/v1/tickets");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("buyer@example.com", null, List.of())
        );

        requestDto = TicketPurchaseRequestDto.builder()
                .userId(UUID.randomUUID())
                .seatId(UUID.randomUUID())
                .eventId(UUID.randomUUID())
                .build();

        responseDto = TicketResponseDto.builder()
                .id(UUID.randomUUID())
                .userId(requestDto.getUserId())
                .seatId(requestDto.getSeatId())
                .eventId(requestDto.getEventId())
                .purchasePrice(BigDecimal.valueOf(500.00))
                .status(TicketStatus.COMPLETED)
                .seatCode("A-01")
                .build();
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Idempotency-Key başlığı eksikse IDEMPOTENCY_KEY_REQUIRED (400) fırlatılır")
    void enforceIdempotency_WhenHeaderMissing_ShouldThrowKeyRequired() throws Throwable {
        assertThatThrownBy(() -> aspect.enforceIdempotency(joinPoint, idempotent))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.IDEMPOTENCY_KEY_REQUIRED));

        verify(joinPoint, never()).proceed();
    }

    @Test
    @DisplayName("İlk istekte metot çalıştırılır ve sonuç COMPLETED olarak Redis'e yazılır")
    void enforceIdempotency_WhenFirstRequest_ShouldProceedAndCacheCompleted() throws Throwable {
        request.addHeader(IdempotencyAspect.IDEMPOTENCY_HEADER, "req-001");
        given(idempotent.key()).willReturn("");
        given(idempotent.expireTimeMs()).willReturn(120_000L);
        given(joinPoint.getArgs()).willReturn(new Object[]{requestDto});
        doReturn(bucket).when(redissonClient).getBucket(
                "idempotency:buyer@example.com:POST:/api/v1/tickets:req-001");
        given(bucket.setIfAbsent(anyString(), any(Duration.class))).willReturn(true);
        given(joinPoint.proceed()).willReturn(responseDto);

        Object result = aspect.enforceIdempotency(joinPoint, idempotent);

        assertThat(result).isEqualTo(responseDto);
        verify(joinPoint).proceed();

        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(bucket).set(jsonCaptor.capture(), any(Duration.class));
        IdempotencyRecord cached = objectMapper.readValue(jsonCaptor.getValue(), IdempotencyRecord.class);
        assertThat(cached.getStatus()).isEqualTo(IdempotencyStatus.COMPLETED);
        assertThat(cached.getResponseBodyJson()).contains(responseDto.getId().toString());
    }

    @Test
    @DisplayName("Aynı Idempotency-Key ve aynı payload ile ikinci istekte metot çalıştırılmadan cache'ten döner")
    void enforceIdempotency_WhenCompletedCacheHit_ShouldReturnCachedWithoutExecution() throws Throwable {
        request.addHeader(IdempotencyAspect.IDEMPOTENCY_HEADER, "req-002");
        given(idempotent.key()).willReturn("");
        given(idempotent.expireTimeMs()).willReturn(120_000L);
        given(joinPoint.getArgs()).willReturn(new Object[]{requestDto});
        given(joinPoint.getSignature()).willReturn(methodSignature);
        doReturn(TicketResponseDto.class).when(methodSignature).getReturnType();

        String payloadHash = sha256(objectMapper.writeValueAsString(new Object[]{requestDto}));
        IdempotencyRecord completedRecord = IdempotencyRecord.builder()
                .status(IdempotencyStatus.COMPLETED)
                .payloadHash(payloadHash)
                .responseBodyJson(objectMapper.writeValueAsString(responseDto))
                .build();

        doReturn(bucket).when(redissonClient).getBucket(anyString());
        given(bucket.setIfAbsent(anyString(), any(Duration.class))).willReturn(false);
        given(bucket.get()).willReturn(objectMapper.writeValueAsString(completedRecord));

        Object result = aspect.enforceIdempotency(joinPoint, idempotent);

        assertThat(result).isInstanceOf(TicketResponseDto.class);
        assertThat(((TicketResponseDto) result).getId()).isEqualTo(responseDto.getId());
        verify(joinPoint, never()).proceed();
    }

    @Test
    @DisplayName("Önceki istek halen PROCESSING durumundaysa IDEMPOTENT_REQUEST_IN_PROGRESS (409) fırlatılır")
    void enforceIdempotency_WhenProcessing_ShouldThrowConflict() throws Throwable {
        request.addHeader(IdempotencyAspect.IDEMPOTENCY_HEADER, "req-003");
        given(idempotent.key()).willReturn("");
        given(idempotent.expireTimeMs()).willReturn(120_000L);
        given(joinPoint.getArgs()).willReturn(new Object[]{requestDto});

        IdempotencyRecord processingRecord = IdempotencyRecord.builder()
                .status(IdempotencyStatus.PROCESSING)
                .payloadHash("some-hash")
                .build();

        doReturn(bucket).when(redissonClient).getBucket(anyString());
        given(bucket.setIfAbsent(anyString(), any(Duration.class))).willReturn(false);
        given(bucket.get()).willReturn(objectMapper.writeValueAsString(processingRecord));

        assertThatThrownBy(() -> aspect.enforceIdempotency(joinPoint, idempotent))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.IDEMPOTENT_REQUEST_IN_PROGRESS));

        verify(joinPoint, never()).proceed();
    }

    @Test
    @DisplayName("Aynı Idempotency-Key ile farklı payload gönderilirse IDEMPOTENCY_PAYLOAD_MISMATCH fırlatılır")
    void enforceIdempotency_WhenPayloadDiffers_ShouldThrowMismatch() throws Throwable {
        request.addHeader(IdempotencyAspect.IDEMPOTENCY_HEADER, "req-004");
        given(idempotent.key()).willReturn("");
        given(idempotent.expireTimeMs()).willReturn(120_000L);
        given(joinPoint.getArgs()).willReturn(new Object[]{requestDto});

        IdempotencyRecord completedRecord = IdempotencyRecord.builder()
                .status(IdempotencyStatus.COMPLETED)
                .payloadHash("different-payload-hash")
                .responseBodyJson("{}")
                .build();

        doReturn(bucket).when(redissonClient).getBucket(anyString());
        given(bucket.setIfAbsent(anyString(), any(Duration.class))).willReturn(false);
        given(bucket.get()).willReturn(objectMapper.writeValueAsString(completedRecord));

        assertThatThrownBy(() -> aspect.enforceIdempotency(joinPoint, idempotent))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.IDEMPOTENCY_PAYLOAD_MISMATCH));

        verify(joinPoint, never()).proceed();
    }

    @Test
    @DisplayName("Hedef metot istisna fırlattığında PROCESSING kilidi Redis'ten silinir")
    void enforceIdempotency_WhenProceedThrows_ShouldDeleteProcessingKey() throws Throwable {
        request.addHeader(IdempotencyAspect.IDEMPOTENCY_HEADER, "req-005");
        given(idempotent.key()).willReturn("");
        given(idempotent.expireTimeMs()).willReturn(120_000L);
        given(joinPoint.getArgs()).willReturn(new Object[]{requestDto});
        doReturn(bucket).when(redissonClient).getBucket(anyString());
        given(bucket.setIfAbsent(anyString(), any(Duration.class))).willReturn(true);
        given(joinPoint.proceed()).willThrow(new BaseException(MessageType.SEAT_LOCK_EXPIRED, "A-01"));

        assertThatThrownBy(() -> aspect.enforceIdempotency(joinPoint, idempotent))
                .isInstanceOf(BaseException.class)
                .satisfies(ex -> assertThat(((BaseException) ex).getMessageType())
                        .isEqualTo(MessageType.SEAT_LOCK_EXPIRED));

        verify(bucket).delete();
        verify(bucket, never()).set(anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("Hedef metot iş kuralı hatası fırlattığında bucket.delete() RedisException atsa bile asıl iş hatası korunur")
    void enforceIdempotency_WhenProceedThrowsAndCleanupFails_ShouldPreserveOriginalBusinessException() throws Throwable {
        request.addHeader(IdempotencyAspect.IDEMPOTENCY_HEADER, "req-006");
        given(idempotent.key()).willReturn("");
        given(idempotent.expireTimeMs()).willReturn(120_000L);
        given(joinPoint.getArgs()).willReturn(new Object[]{requestDto});
        doReturn(bucket).when(redissonClient).getBucket(anyString());
        given(bucket.setIfAbsent(anyString(), any(Duration.class))).willReturn(true);

        BaseException businessException = new BaseException(MessageType.SEAT_LOCK_EXPIRED, "A-01");
        given(joinPoint.proceed()).willThrow(businessException);
        given(bucket.delete()).willThrow(new RedisException("Redis connection lost during cleanup"));

        assertThatThrownBy(() -> aspect.enforceIdempotency(joinPoint, idempotent))
                .isSameAs(businessException);

        verify(bucket).delete();
        verify(bucket, never()).set(anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("bucket.set() RedisException fırlattığında bucket.delete() de başarısız olursa ilk RedisException korunur")
    void enforceIdempotency_WhenBucketSetThrowsRedisExceptionAndCleanupFails_ShouldPreserveOriginalRedisException() throws Throwable {
        request.addHeader(IdempotencyAspect.IDEMPOTENCY_HEADER, "req-007");
        given(idempotent.key()).willReturn("");
        given(idempotent.expireTimeMs()).willReturn(120_000L);
        given(joinPoint.getArgs()).willReturn(new Object[]{requestDto});
        doReturn(bucket).when(redissonClient).getBucket(anyString());
        given(bucket.setIfAbsent(anyString(), any(Duration.class))).willReturn(true);
        given(joinPoint.proceed()).willReturn(responseDto);

        RedisException originalRedisException = new RedisException("Redis write timeout on COMPLETED record");
        RedisException cleanupRedisException = new RedisException("Redis delete timeout during cleanup");
        willThrow(originalRedisException).given(bucket).set(anyString(), any(Duration.class));
        given(bucket.delete()).willThrow(cleanupRedisException);

        assertThatThrownBy(() -> aspect.enforceIdempotency(joinPoint, idempotent))
                .isSameAs(originalRedisException);

        verify(bucket).set(anyString(), any(Duration.class));
        verify(bucket).delete();
    }

    private String sha256(String input) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
    }
}
