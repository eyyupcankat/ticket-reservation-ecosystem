package com.eyyupcankat.ticketreservation.payment.client;

import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentChargeResult;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundRequest;
import com.eyyupcankat.ticketreservation.payment.dto.PaymentRefundResult;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentGatewayException;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentRejectedException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Gerçek bir Iyzico hesabı veya ağ bağlantısı gerektirmeden yerel geliştirme ve entegrasyon
 * testlerinde kullanılan deterministik ödeme ağ geçidi (Mock) istemcisi.
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * <ul>
 *   <li><b>Varsayılan Güvenli Geliştirme Modu:</b> {@code iyzico.mode=mock} olduğunda veya
 *       özellik hiç tanımlanmadığında ({@code matchIfMissing = true}) otomatik olarak aktifleşir.
 *       Böylece geliştirici ortamında gizli API anahtarları olmadan tüm bilet satın alma akışı
 *       uçtan uca çalıştırılabilir.</li>
 *   <li><b>Deterministik Hata Tetikleyicileri:</b> {@code FAIL_DECLINED} ve {@code FAIL_GATEWAY}
 *       özel anahtarları sayesinde kart reddi (kalıcı hata) ile ağ geçidi kesintisi (geçici hata /
 *       Circuit Breaker senaryoları) tekrarlanabilir biçimde test edilebilir.</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "iyzico.mode", havingValue = "mock", matchIfMissing = true)
public class MockPaymentClient implements PaymentClient {

    /** Kart reddi ({@link PaymentRejectedException}) senaryosunu tetikleyen deterministik anahtar. */
    public static final String TRIGGER_FAIL_DECLINED = "FAIL_DECLINED";

    /** Ağ geçidi erişilemez / zaman aşımı ({@link PaymentGatewayException}) senaryosunu tetikleyen anahtar. */
    public static final String TRIGGER_FAIL_GATEWAY = "FAIL_GATEWAY";

    /** Ödemenin sağlayıcı tarafında zaten iade edilmiş olduğu (idempotent tekrar deneme) senaryosunu tetikleyen anahtar. */
    public static final String TRIGGER_ALREADY_REFUNDED = "ALREADY_REFUNDED";

    private static final String DEFAULT_CURRENCY = "TRY";

    /**
     * Ödeme tahsilatını yerel ortamda simüle eder.
     *
     * <p><b>Akış ve Kenar Durumlar:</b>
     * <ul>
     *   <li>{@code cardToken == "FAIL_DECLINED"} -> {@link PaymentRejectedException} fırlatır.</li>
     *   <li>{@code cardToken == "FAIL_GATEWAY"} -> {@link PaymentGatewayException} fırlatır.</li>
     *   <li>Diğer tüm durumlarda {@code mock-pay-<uuid>} ve {@code mock-item-<uuid>} kimlikleriyle
     *       başarılı {@link PaymentChargeResult} döndürür.</li>
     * </ul>
     *
     * @param request Ödeme tahsilat isteği
     * @return Simüle edilmiş ödeme tahsilat sonucu
     * @throws PaymentRejectedException {@code cardToken} değeri {@code FAIL_DECLINED} ise
     * @throws PaymentGatewayException  {@code cardToken} değeri {@code FAIL_GATEWAY} ise
     */
    @Override
    public PaymentChargeResult charge(PaymentChargeRequest request) {
        String cardToken = request.cardToken();

        if (TRIGGER_FAIL_DECLINED.equals(cardToken)) {
            log.warn("[MOCK] Charge declined deterministically: conversationId={}", request.conversationId());
            throw new PaymentRejectedException("MOCK_DECLINED", "Card declined by mock gateway");
        }

        if (TRIGGER_FAIL_GATEWAY.equals(cardToken)) {
            log.warn("[MOCK] Gateway failure simulated on charge: conversationId={}", request.conversationId());
            throw new PaymentGatewayException("Simulated gateway timeout/503");
        }

        String paymentTransId = "mock-pay-" + UUID.randomUUID();
        String paymentItemTransId = "mock-item-" + UUID.randomUUID();
        String currency = (request.currency() != null && !request.currency().isBlank())
                ? request.currency()
                : DEFAULT_CURRENCY;

        log.info("[MOCK] Charge succeeded: conversationId={}, paymentTransId={}, paymentItemTransId={}, amount={} {}",
                request.conversationId(), paymentTransId, paymentItemTransId, request.amount(), currency);

        return new PaymentChargeResult(
                paymentTransId,
                paymentItemTransId,
                request.amount(),
                currency,
                Instant.now());
    }

    /**
     * Ödeme iadesini yerel ortamda simüle eder.
     *
     * <p><b>Akış ve Kenar Durumlar:</b>
     * <ul>
     *   <li>{@code paymentTransId} değeri {@code FAIL_GATEWAY} ile başlıyorsa {@link PaymentGatewayException} fırlatır.</li>
     *   <li>{@code paymentTransId} değeri {@code FAIL_DECLINED} ile başlıyorsa {@link PaymentRejectedException} fırlatır.</li>
     *   <li>{@code paymentTransId} değeri {@code ALREADY_REFUNDED} ile başlıyorsa {@code already-refunded-<paymentTransId>}
     *       kimliği ile idempotent {@link PaymentRefundResult} döndürür.</li>
     *   <li>Diğer durumlarda {@code mock-refund-<uuid>} kimliği ile başarılı {@link PaymentRefundResult} döndürür.</li>
     * </ul>
     *
     * @param request Ödeme iade isteği
     * @return Simüle edilmiş iade sonucu
     * @throws PaymentGatewayException  {@code paymentTransId} {@code FAIL_GATEWAY} ön ekiyle başlıyorsa
     * @throws PaymentRejectedException {@code paymentTransId} {@code FAIL_DECLINED} ön ekiyle başlıyorsa
     */
    @Override
    public PaymentRefundResult refund(PaymentRefundRequest request) {
        String paymentTransId = request.paymentTransId();

        if (paymentTransId != null && paymentTransId.startsWith(TRIGGER_FAIL_GATEWAY)) {
            log.warn("[MOCK] Gateway failure simulated on refund: paymentTransId={}", paymentTransId);
            throw new PaymentGatewayException("Simulated refund gateway timeout/503");
        }

        if (paymentTransId != null && paymentTransId.startsWith(TRIGGER_FAIL_DECLINED)) {
            log.warn("[MOCK] Refund declined deterministically: paymentTransId={}", paymentTransId);
            throw new PaymentRejectedException("MOCK_REFUND_DECLINED", "Refund declined by mock gateway");
        }

        if (paymentTransId != null && paymentTransId.startsWith(TRIGGER_ALREADY_REFUNDED)) {
            String idempotentRefundId = "already-refunded-" + paymentTransId;
            log.info("[MOCK] Payment already refunded (idempotent retry): conversationId={}, paymentTransId={}, refundTransId={}",
                    request.conversationId(), paymentTransId, idempotentRefundId);
            return new PaymentRefundResult(
                    idempotentRefundId,
                    paymentTransId,
                    request.amount(),
                    Instant.now());
        }

        String refundTransId = "mock-refund-" + UUID.randomUUID();
        log.info("[MOCK] Refund succeeded: conversationId={}, paymentTransId={}, refundTransId={}, amount={}",
                request.conversationId(), paymentTransId, refundTransId, request.amount());

        return new PaymentRefundResult(
                refundTransId,
                paymentTransId,
                request.amount(),
                Instant.now());
    }

    /**
     * Pazaryeri emanet (escrow) onayını yerel ortamda simüle eder.
     *
     * <p>{@code paymentItemTransId} değeri {@code FAIL_GATEWAY} ile başlıyorsa
     * {@link PaymentGatewayException} fırlatır; aksi hâlde onay bilgisini INFO seviyesinde loglar.
     *
     * @param paymentItemTransId Onaylanacak ödeme kalemi işlem kimliği
     * @throws PaymentGatewayException {@code paymentItemTransId} {@code FAIL_GATEWAY} ön ekiyle başlıyorsa
     */
    @Override
    public void approveEscrow(String paymentItemTransId) {
        if (paymentItemTransId != null && paymentItemTransId.startsWith(TRIGGER_FAIL_GATEWAY)) {
            log.warn("[MOCK] Gateway failure simulated on escrow approval: paymentItemTransId={}", paymentItemTransId);
            throw new PaymentGatewayException("Simulated escrow approval gateway timeout/503");
        }

        log.info("[MOCK] Escrow approved: paymentItemTransId={}", paymentItemTransId);
    }
}
