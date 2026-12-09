package com.eyyupcankat.ticketreservation.payment.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.payment.client.PaymentClient;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeResult;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundResult;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentGatewayException;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentRejectedException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * {@link PaymentService} arayüzünün Resilience4j (Circuit Breaker + Retry) korumalı ve
 * fail-secure (güvenli hata kapatma) prensipli implementasyonu.
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * <ul>
 *   <li><b>Programatik Dayanıklılık Katmanı:</b> Harici ödeme ağ geçidine yapılan tüm çağrıları
 *       {@code Retry(CircuitBreaker(call))} sırasıyla sarmalar. Böylece geçici ağ dalgalanmaları
 *       kontrollü biçimde yeniden denenirken, sürekli hata veren ağ geçidi devre kesici (OPEN)
 *       durumuna geçirilerek sistem kaynakları korunur.</li>
 *   <li><b>Fail-Secure İlkesi:</b> Hiçbir ödeme veya iade hatası sessizce yutulmaz ya da sahte
 *       başarı/null döndürülmez. Geçersiz girişler çağrı yapılmadan reddedilir; ağ geçidi kesintileri
 *       ve kalıcı kart redleri açık {@link BaseException} türlerine dönüştürülür.</li>
 * </ul>
 */
@Slf4j
@Service
public class PaymentServiceImpl implements PaymentService {

    private final PaymentClient paymentClient;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;

    /**
     * Yapıcı enjeksiyon (constructor injection) ile ödeme istemcisini ve Resilience4j bileşenlerini alır.
     *
     * @param paymentClient  Aktif ödeme moduna (mock/live) göre enjekte edilen {@link PaymentClient}
     * @param circuitBreaker Ödeme ağ geçidi çağrılarını koruyan {@link CircuitBreaker} bean'i
     * @param retry          Geçici ağ geçidi hatalarında tekrar deneme uygulayan {@link Retry} bean'i
     */
    // Birden fazla CircuitBreaker/Retry bean'i tanımlı olduğundan (payment ve subMerchant)
    // NoUniqueBeanDefinitionException önlemek için @Qualifier ile açıkça ödeme bean'leri seçilir.
    public PaymentServiceImpl(
            PaymentClient paymentClient,
            @Qualifier("iyzicoPaymentCircuitBreaker") CircuitBreaker circuitBreaker,
            @Qualifier("iyzicoPaymentRetry") Retry retry) {
        this.paymentClient = Objects.requireNonNull(paymentClient, "PaymentClient must not be null");
        this.circuitBreaker = Objects.requireNonNull(circuitBreaker, "CircuitBreaker must not be null");
        this.retry = Objects.requireNonNull(retry, "Retry must not be null");
    }

    /**
     * Ödeme tahsilat isteğini doğrular ve Resilience4j koruması altında ağ geçidine iletir.
     *
     * <p><b>Akış ve Hata Yönetimi:</b>
     * <ol>
     *   <li>İstek nesnesi, tutar (&gt; 0), para birimi ve kart token'ı fail-secure olarak doğrulanır.</li>
     *   <li>{@link PaymentClient#charge(PaymentChargeRequest)} çağrısı {@code Retry -> CircuitBreaker}
     *       zinciriyle çalıştırılır.</li>
     *   <li>Kart reddi ({@link PaymentRejectedException}) tekrar denenmeden {@link MessageType#PAYMENT_REJECTED}
     *       hatasına; devre açık ({@link CallNotPermittedException}) veya ağ geçidi hatası
     *       ({@link PaymentGatewayException}) ise {@link MessageType#PAYMENT_GATEWAY_UNAVAILABLE} hatasına çevrilir.</li>
     * </ol>
     *
     * @param request Ödeme tahsilat isteği
     * @return Başarılı tahsilat sonucu
     * @throws BaseException Geçersiz istek ({@code INVALID_PAYMENT_REQUEST}), kart reddi ({@code PAYMENT_REJECTED})
     *                       veya ağ geçidi erişilemez ({@code PAYMENT_GATEWAY_UNAVAILABLE}) durumlarında
     */
    @Override
    public PaymentChargeResult charge(PaymentChargeRequest request) {
        validateChargeRequest(request);
        return executeWithResilience(
                () -> paymentClient.charge(request),
                MessageType.PAYMENT_GATEWAY_UNAVAILABLE,
                "charge");
    }

    /**
     * İade isteğini doğrular ve Resilience4j koruması altında ağ geçidine iletir.
     *
     * <p>İade sırasında ağ geçidi erişilemez veya devre kesici açık ise özellikle
     * {@link MessageType#REFUND_GATEWAY_UNAVAILABLE} fırlatılarak çağıran servisin
     * iade telafi (reconciliation) akışını ayırt edebilmesi sağlanır.
     *
     * @param request Ödeme iade isteği
     * @return Başarılı iade sonucu
     * @throws BaseException Geçersiz istek ({@code INVALID_PAYMENT_REQUEST}), iş kuralı reddi ({@code PAYMENT_REJECTED})
     *                       veya iade ağ geçidi erişilemez ({@code REFUND_GATEWAY_UNAVAILABLE}) durumlarında
     */
    @Override
    public PaymentRefundResult refund(PaymentRefundRequest request) {
        validateRefundRequest(request);
        return executeWithResilience(
                () -> paymentClient.refund(request),
                MessageType.REFUND_GATEWAY_UNAVAILABLE,
                "refund");
    }

    /**
     * Pazaryeri emanet (escrow) onay isteğini doğrular ve Resilience4j koruması altında çalıştırır.
     *
     * @param paymentItemTransId Onaylanacak ödeme kalemi işlem kimliği
     * @throws BaseException Geçersiz işlem kimliği ({@code INVALID_PAYMENT_REQUEST}), ağ geçidi reddi
     *                       ({@code PAYMENT_REJECTED}) veya erişilemezlik ({@code PAYMENT_GATEWAY_UNAVAILABLE}) durumunda
     */
    @Override
    public void approveEscrow(String paymentItemTransId) {
        if (paymentItemTransId == null || paymentItemTransId.isBlank()) {
            throw new BaseException(
                    MessageType.INVALID_PAYMENT_REQUEST,
                    "Payment item transaction ID must not be blank");
        }
        executeWithResilience(
                () -> {
                    paymentClient.approveEscrow(paymentItemTransId);
                    return null;
                },
                MessageType.PAYMENT_GATEWAY_UNAVAILABLE,
                "approveEscrow");
    }

    /**
     * Harici ödeme çağrısını programatik {@code Retry(CircuitBreaker(call))} zinciriyle yürütür.
     *
     * <p><b>Neden Retry dışta, CircuitBreaker içte?</b>
     * Her tekrar deneme (retry attempt) devre kesiciden geçtiği için gerçek başarısızlık oranı
     * doğru ölçülür. Ayrıca denemeler sırasında devre kesici {@code OPEN} durumuna geçerse bir
     * sonraki deneme anında {@link CallNotPermittedException} alır; {@code Retry} bu istisnayı
     * yok saydığı ({@code ignoreExceptions}) için zaten çökmüş olan ağ geçidine gereksiz tekrar
     * istek fırtınası (retry storm) gönderilmesi engellenir.
     */
    private <T> T executeWithResilience(
            Supplier<T> gatewayCall,
            MessageType gatewayUnavailableType,
            String operationName) {
        Supplier<T> circuitProtectedCall = CircuitBreaker.decorateSupplier(circuitBreaker, gatewayCall);
        Supplier<T> resilientCall = Retry.decorateSupplier(retry, circuitProtectedCall);

        try {
            return resilientCall.get();
        } catch (PaymentRejectedException ex) {
            log.warn("Payment operation '{}' rejected by gateway [errorCode={}]: {}",
                    operationName, ex.getErrorCode(), ex.getMessage());
            throw new BaseException(MessageType.PAYMENT_REJECTED, ex.getMessage());
        } catch (CallNotPermittedException ex) {
            log.error("Payment operation '{}' short-circuited because circuit breaker '{}' is OPEN",
                    operationName, circuitBreaker.getName());
            throw new BaseException(gatewayUnavailableType);
        } catch (PaymentGatewayException ex) {
            log.error("Payment operation '{}' failed after resilience policies: {}",
                    operationName, ex.getMessage(), ex);
            throw new BaseException(gatewayUnavailableType);
        }
    }

    private void validateChargeRequest(PaymentChargeRequest request) {
        if (request == null) {
            throw new BaseException(MessageType.INVALID_PAYMENT_REQUEST, "Payment charge request must not be null");
        }
        if (request.amount() == null || request.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BaseException(MessageType.INVALID_PAYMENT_REQUEST, "Payment amount must be greater than zero");
        }
        if (request.currency() == null || request.currency().isBlank()) {
            throw new BaseException(MessageType.INVALID_PAYMENT_REQUEST, "Currency must not be blank");
        }
        if (request.cardToken() == null || request.cardToken().isBlank()) {
            throw new BaseException(MessageType.INVALID_PAYMENT_REQUEST, "Card token must not be blank");
        }
        if (request.subMerchantPrice() != null && request.subMerchantPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BaseException(
                    MessageType.INVALID_PAYMENT_REQUEST,
                    "Sub-merchant price must be greater than zero when provided");
        }
    }

    private void validateRefundRequest(PaymentRefundRequest request) {
        if (request == null) {
            throw new BaseException(MessageType.INVALID_PAYMENT_REQUEST, "Payment refund request must not be null");
        }
        if (request.paymentTransId() == null || request.paymentTransId().isBlank()) {
            throw new BaseException(
                    MessageType.INVALID_PAYMENT_REQUEST,
                    "Payment transaction ID must not be blank");
        }
        if (request.amount() == null || request.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BaseException(MessageType.INVALID_PAYMENT_REQUEST, "Refund amount must be greater than zero");
        }
    }
}
