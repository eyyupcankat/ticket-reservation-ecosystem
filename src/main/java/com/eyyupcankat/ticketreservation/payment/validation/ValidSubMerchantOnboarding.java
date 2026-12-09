package com.eyyupcankat.ticketreservation.payment.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Alt üye işyeri (Sub-Merchant KYC) başvuru DTO'su üzerinde çapraz alan (cross-field) ve
 * matematiksel sağlama (TCKN 10./11. hane &amp; TR IBAN Mod-97) doğrulamalarını tetikleyen
 * Jakarta Bean Validation sınıf düzeyi kısıt anotasyonudur.
 *
 * <p><b>Doğrulama Kapsamı ({@link SubMerchantOnboardingValidator}):</b>
 * <ul>
 *   <li><b>TR IBAN:</b> Boşluksuz, büyük harf normalize edilmiş {@code ^TR[0-9]{24}$} biçimi ve
 *       ISO 13616 Mod-97 sağlama toplamı ({@code mod 97 == 1}).</li>
 *   <li><b>Çapraz Alan Kuralı:</b> {@code PERSONAL} ve {@code PRIVATE_COMPANY} tiplerinde
 *       {@code tckn} zorunlu ve {@code vkn} boş olmalıdır; {@code LIMITED_OR_JOINT_STOCK_COMPANY}
 *       tipinde ise {@code vkn} zorunlu ve {@code tckn} boş olmalıdır.</li>
 *   <li><b>TCKN &amp; VKN:</b> TCKN için {@code ^[1-9][0-9]{10}$} + 10. ve 11. hane algoritması;
 *       VKN için {@code ^[0-9]{10}$} biçimi.</li>
 * </ul>
 */
@Documented
@Constraint(validatedBy = SubMerchantOnboardingValidator.class)
@Target({ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidSubMerchantOnboarding {

    String message() default "Invalid sub-merchant onboarding payload";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
