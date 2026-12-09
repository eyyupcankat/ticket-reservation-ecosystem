package com.eyyupcankat.ticketreservation.payment.service;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.payment.client.SubMerchantClient;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantCreateCommand;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantCreateResult;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantOnboardingRequestDto;
import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantResponseDto;
import com.eyyupcankat.ticketreservation.payment.enums.SubMerchantType;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentGatewayException;
import com.eyyupcankat.ticketreservation.payment.exception.PaymentRejectedException;
import com.eyyupcankat.ticketreservation.payment.util.SensitiveDataMasker;
import com.eyyupcankat.ticketreservation.payment.validation.SubMerchantOnboardingValidator;
import com.eyyupcankat.ticketreservation.user.entity.User;
import com.eyyupcankat.ticketreservation.user.enums.Role;
import com.eyyupcankat.ticketreservation.user.repository.UserRepository;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * {@link SubMerchantService} arayüzünün Resilience4j korumalı, IDOR-güvenli ve KVKK uyumlu
 * implementasyonudur.
 *
 * <p><b>Mimarideki Rolü ve Güvenlik İlkeleri:</b>
 * <ul>
 *   <li><b>IDOR Koruması:</b> Hedef organizatör kullanıcı, istek gövdesinden alınan bir ID ile
 *       değil, doğrudan Spring Security kimlik doğrulama bağlamındaki e-posta adresiyle
 *       ({@code organizerEmail}) bulunur.</li>
 *   <li><b>KVKK Veri Minimasyonu:</b> Ham TCKN, VKN ve IBAN yalnızca harici Iyzico çağrısı
 *       için bellekte tutulur; veritabanına yalnızca {@link SensitiveDataMasker} ile üretilen
 *       maskelenmiş temsiller yazılır ve ham değerler asla loglanmaz.</li>
 *   <li><b>Dayanıklılık İzolasyonu:</b> {@code iyzicoSubMerchantCircuitBreaker} ve
 *       {@code iyzicoSubMerchantRetry} bean'leri kullanılarak KYC ağ geçidi arızalarının bilet
 *       ödeme devresini etkilemesi önlenir.</li>
 * </ul>
 */
@Slf4j
@Service
public class SubMerchantServiceImpl implements SubMerchantService {

    private final UserRepository userRepository;
    private final SubMerchantClient subMerchantClient;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;

    /**
     * Yapıcı enjeksiyon ile kullanıcı deposunu, alt üye işyeri istemcisini ve KYC'ye özel
     * Resilience4j bileşenlerini alır.
     *
     * @param userRepository    Organizatör kaydını okumak ve güncellemek için {@link UserRepository}
     * @param subMerchantClient Aktif moda (mock/live) göre enjekte edilen {@link SubMerchantClient}
     * @param circuitBreaker    KYC çağrılarını koruyan {@link CircuitBreaker} bean'i
     * @param retry             Geçici KYC ağ geçidi hatalarında tekrar deneme uygulayan {@link Retry} bean'i
     */
    // Ödeme ve alt üye işyeri için ayrı CircuitBreaker/Retry bean'leri bulunduğundan
    // @Qualifier ile iyzicoSubMerchant* bean'leri açıkça seçilir.
    public SubMerchantServiceImpl(
            UserRepository userRepository,
            SubMerchantClient subMerchantClient,
            @Qualifier("iyzicoSubMerchantCircuitBreaker") CircuitBreaker circuitBreaker,
            @Qualifier("iyzicoSubMerchantRetry") Retry retry) {
        this.userRepository = Objects.requireNonNull(userRepository, "UserRepository must not be null");
        this.subMerchantClient = Objects.requireNonNull(subMerchantClient, "SubMerchantClient must not be null");
        this.circuitBreaker = Objects.requireNonNull(circuitBreaker, "CircuitBreaker must not be null");
        this.retry = Objects.requireNonNull(retry, "Retry must not be null");
    }

    /**
     * Organizatörün alt üye işyeri (Sub-Merchant KYC) başvurusunu doğrular, Resilience4j
     * korumalı ağ geçidi çağrısını yürütür ve başarı durumunda maskelenmiş bilgileri kaydeder.
     *
     * <p><b>Akış ve Kenar Durumlar:</b>
     * <ol>
     *   <li>Kimliği doğrulanmış e-posta ile kullanıcı bulunur; {@link Role#ORGANIZER} değilse
     *       {@code ACCESS_DENIED}, askıya alınmışsa {@code ACCOUNT_SUSPENDED} fırlatılır.</li>
     *   <li>Kullanıcının zaten kayıtlı bir {@code subMerchantKey} değeri varsa HTTP 409
     *       ({@code SUB_MERCHANT_ALREADY_REGISTERED}) ile reddedilir.</li>
     *   <li>{@code Retry(CircuitBreaker(call))} zinciriyle {@link SubMerchantClient#createSubMerchant}
     *       çağrılır.</li>
     *   <li>{@link PaymentRejectedException} durumunda {@code isVerified} {@code false} kalır ve
     *       {@link MessageType#SUB_MERCHANT_VERIFICATION_FAILED} fırlatılır.</li>
     *   <li>{@link PaymentGatewayException} veya {@link CallNotPermittedException} durumunda
     *       {@code isVerified} {@code false} kalır ve
     *       {@link MessageType#SUB_MERCHANT_GATEWAY_UNAVAILABLE} fırlatılır.</li>
     *   <li>Başarı durumunda {@code subMerchantKey}, {@code subMerchantType}, maskelenmiş
     *       kimlik/IBAN ve {@code isVerified=true} kaydedilerek {@link SubMerchantResponseDto}
     *       döndürülür.</li>
     * </ol>
     *
     * @param organizerEmail Kimliği doğrulanmış organizatörün e-posta adresi
     * @param request        Alt üye işyeri KYC başvuru DTO'su
     * @return Kaydedilen alt üye işyeri özeti
     * @throws BaseException Yetkisiz erişim, askıya alınmış hesap, mükerrer kayıt, KYC reddi
     *                       veya ağ geçidi kesintisi durumlarında
     */
    @Override
    @Transactional
    public SubMerchantResponseDto onboardSubMerchant(
            String organizerEmail,
            SubMerchantOnboardingRequestDto request) {
        if (organizerEmail == null || organizerEmail.isBlank()) {
            throw new BaseException(MessageType.UNAUTHORIZED);
        }
        if (request == null) {
            throw new BaseException(MessageType.INVALID_PAYMENT_REQUEST, "Sub-merchant request must not be null");
        }

        User organizer = userRepository.findByEmailIgnoreCase(organizerEmail)
                .orElseThrow(() -> new BaseException(MessageType.USER_NOT_FOUND, "email", organizerEmail));

        if (organizer.getRole() != Role.ORGANIZER) {
            throw new BaseException(MessageType.ACCESS_DENIED);
        }
        if (organizer.isSuspended()) {
            throw new BaseException(MessageType.ACCOUNT_SUSPENDED);
        }
        if (organizer.getSubMerchantKey() != null && !organizer.getSubMerchantKey().isBlank()) {
            throw new BaseException(MessageType.SUB_MERCHANT_ALREADY_REGISTERED);
        }

        String normalizedIban = SubMerchantOnboardingValidator.normalizeIban(request.iban());
        String tckn = trimOrNull(request.tckn());
        String vkn = trimOrNull(request.vkn());
        String contactEmail = firstNonBlank(trimOrNull(request.email()), organizer.getEmail());
        String gsmNumber = firstNonBlank(trimOrNull(request.gsmNumber()), organizer.getPhoneNumber());

        SubMerchantCreateCommand command = new SubMerchantCreateCommand(
                "submerchant-" + organizer.getId() + "-" + UUID.randomUUID(),
                organizer.getId().toString(),
                request.subMerchantType(),
                normalizedIban,
                tckn,
                vkn,
                request.contactName().trim(),
                request.address().trim(),
                trimOrNull(request.companyName()),
                contactEmail,
                gsmNumber);

        SubMerchantCreateResult result = executeWithResilience(command);

        String rawIdentity = (request.subMerchantType() == SubMerchantType.LIMITED_OR_JOINT_STOCK_COMPANY)
                ? vkn
                : tckn;
        String identityMasked = SensitiveDataMasker.maskIdentity(rawIdentity);
        String ibanMasked = SensitiveDataMasker.maskIban(normalizedIban);

        organizer.setSubMerchantKey(result.subMerchantKey());
        organizer.setSubMerchantType(request.subMerchantType());
        organizer.setIdentityMasked(identityMasked);
        organizer.setIbanMasked(ibanMasked);
        organizer.setVerified(true);

        User savedOrganizer = userRepository.save(organizer);
        log.info("Organizer sub-merchant onboarding completed: organizerId={}, type={}, subMerchantKey={}",
                savedOrganizer.getId(), savedOrganizer.getSubMerchantType(), savedOrganizer.getSubMerchantKey());

        return new SubMerchantResponseDto(
                savedOrganizer.getSubMerchantKey(),
                savedOrganizer.getSubMerchantType(),
                savedOrganizer.getIdentityMasked(),
                savedOrganizer.getIbanMasked(),
                savedOrganizer.isVerified());
    }

    private SubMerchantCreateResult executeWithResilience(SubMerchantCreateCommand command) {
        Supplier<SubMerchantCreateResult> circuitProtectedCall =
                CircuitBreaker.decorateSupplier(circuitBreaker, () -> subMerchantClient.createSubMerchant(command));
        Supplier<SubMerchantCreateResult> resilientCall =
                Retry.decorateSupplier(retry, circuitProtectedCall);

        try {
            return resilientCall.get();
        } catch (PaymentRejectedException ex) {
            log.warn("Sub-merchant onboarding rejected by gateway [externalId={}, errorCode={}]: {}",
                    command.subMerchantExternalId(), ex.getErrorCode(), ex.getMessage());
            throw new BaseException(MessageType.SUB_MERCHANT_VERIFICATION_FAILED, ex.getMessage());
        } catch (CallNotPermittedException ex) {
            log.error("Sub-merchant onboarding short-circuited because circuit breaker '{}' is OPEN",
                    circuitBreaker.getName());
            throw new BaseException(MessageType.SUB_MERCHANT_GATEWAY_UNAVAILABLE);
        } catch (PaymentGatewayException ex) {
            log.error("Sub-merchant onboarding failed due to gateway unavailability [externalId={}]: {}",
                    command.subMerchantExternalId(), ex.getMessage(), ex);
            throw new BaseException(MessageType.SUB_MERCHANT_GATEWAY_UNAVAILABLE);
        }
    }

    private String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String firstNonBlank(String primary, String fallback) {
        return (primary != null && !primary.isBlank()) ? primary : fallback;
    }
}
