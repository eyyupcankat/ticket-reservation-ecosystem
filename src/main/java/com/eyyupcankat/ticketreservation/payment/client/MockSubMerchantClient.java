package com.eyyupcankat.ticketreservation.payment.client;

import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantCreateCommand;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantCreateResult;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentGatewayException;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentRejectedException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Gerçek Iyzico bağlantısı gerektirmeden yerel geliştirme ve test ortamlarında kullanılan
 * deterministik alt üye işyeri (Sub-Merchant KYC) mock istemcisidir.
 *
 * <p><b>Mimarideki Rolü:</b>
 * <ul>
 *   <li>{@code iyzico.mode=mock} olduğunda veya özellik hiç tanımlanmadığında
 *       ({@code matchIfMissing = true}) otomatik olarak aktifleşir.</li>
 *   <li>{@code contactName} veya {@code companyName} alanlarındaki deterministik tetikleyiciler
 *       ({@value #TRIGGER_FAIL_REJECTED}, {@value #TRIGGER_FAIL_GATEWAY}) sayesinde KYC reddi ve
 *       ağ geçidi kesintisi senaryoları tekrarlanabilir şekilde test edilebilir.</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "iyzico.mode", havingValue = "mock", matchIfMissing = true)
public class MockSubMerchantClient implements SubMerchantClient {

    /** KYC doğrulama reddi ({@link PaymentRejectedException}) senaryosunu tetikleyen anahtar. */
    public static final String TRIGGER_FAIL_REJECTED = "FAIL_REJECTED";

    /** Ağ geçidi erişilemez / zaman aşımı ({@link PaymentGatewayException}) senaryosunu tetikleyen anahtar. */
    public static final String TRIGGER_FAIL_GATEWAY = "FAIL_GATEWAY";

    /**
     * Alt üye işyeri kaydını yerel ortamda simüle eder.
     *
     * <p><b>Akış ve Kenar Durumlar:</b>
     * <ul>
     *   <li>{@code contactName} veya {@code companyName} değeri {@value #TRIGGER_FAIL_REJECTED} ise
     *       {@link PaymentRejectedException} fırlatır.</li>
     *   <li>{@code contactName} veya {@code companyName} değeri {@value #TRIGGER_FAIL_GATEWAY} ise
     *       {@link PaymentGatewayException} fırlatır.</li>
     *   <li>Diğer tüm durumlarda {@code mock-sub-merchant-<uuid>} anahtarıyla başarılı
     *       {@link SubMerchantCreateResult} döndürür.</li>
     * </ul>
     *
     * @param command Alt üye işyeri oluşturma komutu (ham TCKN/VKN/IBAN asla loglanmaz)
     * @return Simüle edilmiş alt üye işyeri kayıt sonucu
     * @throws PaymentRejectedException Tetikleyici {@value #TRIGGER_FAIL_REJECTED} ise
     * @throws PaymentGatewayException  Tetikleyici {@value #TRIGGER_FAIL_GATEWAY} ise
     */
    @Override
    public SubMerchantCreateResult createSubMerchant(SubMerchantCreateCommand command) {
        Objects.requireNonNull(command, "SubMerchantCreateCommand must not be null");

        if (matchesTrigger(command, TRIGGER_FAIL_REJECTED)) {
            log.warn("[MOCK] Sub-merchant onboarding rejected deterministically: conversationId={}, externalId={}",
                    command.conversationId(), command.subMerchantExternalId());
            throw new PaymentRejectedException(
                    "MOCK_SUB_MERCHANT_REJECTED",
                    "Sub-merchant KYC rejected by mock gateway");
        }

        if (matchesTrigger(command, TRIGGER_FAIL_GATEWAY)) {
            log.warn("[MOCK] Sub-merchant gateway failure simulated: conversationId={}, externalId={}",
                    command.conversationId(), command.subMerchantExternalId());
            throw new PaymentGatewayException("Simulated sub-merchant gateway timeout/503");
        }

        String subMerchantKey = "mock-sub-merchant-" + UUID.randomUUID();
        log.info("[MOCK] Sub-merchant onboarding succeeded: conversationId={}, externalId={}, type={}, subMerchantKey={}",
                command.conversationId(),
                command.subMerchantExternalId(),
                command.subMerchantType(),
                subMerchantKey);

        return new SubMerchantCreateResult(subMerchantKey, Instant.now());
    }

    private boolean matchesTrigger(SubMerchantCreateCommand command, String trigger) {
        return trigger.equals(command.contactName()) || trigger.equals(command.companyName());
    }
}
