package com.eyyupcankat.ticketreservation.payment.validation;

import com.eyyupcankat.ticketreservation.payment.dto.SubMerchantOnboardingRequestDto;
import com.eyyupcankat.ticketreservation.payment.enums.SubMerchantType;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.math.BigInteger;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * {@link ValidSubMerchantOnboarding} anotasyonunun Jakarta Bean Validation doğrulayıcısıdır.
 *
 * <p><b>Mimari Rolü:</b>
 * Basit {@code @NotBlank}/{@code @Pattern} anotasyonlarıyla ifade edilemeyen çapraz alan
 * bağımlılıklarını (tüzel kişilik tipine göre TCKN vs. VKN zorunluluğu) ve gerçek matematiksel
 * sağlama toplamlarını (ISO 13616 IBAN Mod-97 ve T.C. Kimlik No 10./11. hane algoritması)
 * controller katmanına girmeden önce fail-secure olarak doğrular.
 */
public class SubMerchantOnboardingValidator
        implements ConstraintValidator<ValidSubMerchantOnboarding, SubMerchantOnboardingRequestDto> {

    private static final Pattern TR_IBAN_PATTERN = Pattern.compile("^TR[0-9]{24}$");
    private static final Pattern TCKN_PATTERN = Pattern.compile("^[1-9][0-9]{10}$");
    private static final Pattern VKN_PATTERN = Pattern.compile("^[0-9]{10}$");
    private static final BigInteger IBAN_MOD_97 = BigInteger.valueOf(97);

    /**
     * Alt üye işyeri başvuru DTO'sunu IBAN, TCKN/VKN ve çapraz alan kurallarına göre doğrular.
     *
     * <p>Her ihlal ilgili alan adına ({@code iban}, {@code tckn}, {@code vkn}) bağlanarak
     * {@code @RestControllerAdvice} tarafından istemciye alan bazlı hata mesajı dönülmesi sağlanır.
     *
     * @param dto     Doğrulanacak başvuru DTO'su
     * @param context Jakarta Validation bağlamı
     * @return Tüm kurallar sağlanıyorsa {@code true}, aksi hâlde {@code false}
     */
    @Override
    public boolean isValid(SubMerchantOnboardingRequestDto dto, ConstraintValidatorContext context) {
        if (dto == null) {
            return true;
        }

        boolean valid = true;
        context.disableDefaultConstraintViolation();

        // 1. TR IBAN doğrulaması (boş/null durumu alan düzeyindeki @NotBlank tarafından yakalanır)
        if (dto.iban() != null && !dto.iban().isBlank()) {
            String normalizedIban = normalizeIban(dto.iban());
            if (!isValidTurkishIban(normalizedIban)) {
                addViolation(context, "iban", "Invalid Turkish IBAN format or Mod-97 checksum");
                valid = false;
            }
        }

        // 2. Tüzel kişilik tipine göre TCKN / VKN çapraz alan doğrulaması
        SubMerchantType type = dto.subMerchantType();
        if (type != null) {
            String tckn = trimOrNull(dto.tckn());
            String vkn = trimOrNull(dto.vkn());

            if (type == SubMerchantType.PERSONAL || type == SubMerchantType.PRIVATE_COMPANY) {
                if (tckn == null) {
                    addViolation(context, "tckn",
                            "TCKN is required for PERSONAL and PRIVATE_COMPANY sub-merchants");
                    valid = false;
                } else if (!isValidTckn(tckn)) {
                    addViolation(context, "tckn", "Invalid TCKN format or checksum");
                    valid = false;
                }

                if (vkn != null) {
                    addViolation(context, "vkn",
                            "VKN must be blank for PERSONAL and PRIVATE_COMPANY sub-merchants");
                    valid = false;
                }
            } else if (type == SubMerchantType.LIMITED_OR_JOINT_STOCK_COMPANY) {
                if (vkn == null) {
                    addViolation(context, "vkn",
                            "VKN is required for LIMITED_OR_JOINT_STOCK_COMPANY sub-merchants");
                    valid = false;
                } else if (!VKN_PATTERN.matcher(vkn).matches()) {
                    addViolation(context, "vkn", "VKN must be exactly 10 digits");
                    valid = false;
                }

                if (tckn != null) {
                    addViolation(context, "tckn",
                            "TCKN must be blank for LIMITED_OR_JOINT_STOCK_COMPANY sub-merchants");
                    valid = false;
                }
            }
        }

        return valid;
    }

    /**
     * Ham IBAN metnindeki tüm boşlukları temizler ve büyük harfe çevirir.
     *
     * @param rawIban Ham IBAN metni
     * @return Normalize edilmiş IBAN metni
     */
    public static String normalizeIban(String rawIban) {
        return rawIban.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }

    /**
     * Normalize edilmiş TR IBAN'ın {@code ^TR[0-9]{24}$} biçimini ve ISO 13616 Mod-97
     * sağlama toplamını ({@code mod 97 == 1}) doğrular.
     *
     * @param normalizedIban Boşluksuz ve büyük harfe çevrilmiş IBAN
     * @return Geçerli bir TR IBAN ise {@code true}
     */
    public static boolean isValidTurkishIban(String normalizedIban) {
        if (normalizedIban == null || !TR_IBAN_PATTERN.matcher(normalizedIban).matches()) {
            return false;
        }

        // ISO 13616 Mod-97: İlk 4 karakteri sona taşı, harfleri A=10..Z=35 sayılarına çevir.
        String rearranged = normalizedIban.substring(4) + normalizedIban.substring(0, 4);
        StringBuilder numericIban = new StringBuilder(rearranged.length() + 4);
        for (int i = 0; i < rearranged.length(); i++) {
            char ch = rearranged.charAt(i);
            if (ch >= '0' && ch <= '9') {
                numericIban.append(ch);
            } else if (ch >= 'A' && ch <= 'Z') {
                numericIban.append(ch - 'A' + 10);
            } else {
                return false;
            }
        }

        return new BigInteger(numericIban.toString()).mod(IBAN_MOD_97).intValue() == 1;
    }

    /**
     * 11 haneli T.C. Kimlik Numarasının biçimini ({@code ^[1-9][0-9]{10}$}) ve 10. / 11. hane
     * matematiksel sağlama algoritmasını doğrular.
     *
     * @param tckn Doğrulanacak TCKN metni
     * @return Matematiksel olarak geçerli TCKN ise {@code true}
     */
    public static boolean isValidTckn(String tckn) {
        if (tckn == null || !TCKN_PATTERN.matcher(tckn).matches()) {
            return false;
        }

        int[] digits = new int[11];
        for (int i = 0; i < 11; i++) {
            digits[i] = tckn.charAt(i) - '0';
        }

        int oddSum = digits[0] + digits[2] + digits[4] + digits[6] + digits[8];
        int evenSum = digits[1] + digits[3] + digits[5] + digits[7];

        // Negatif ara sonuçlarda Java'nın % operatörü negatif dönebileceğinden floorMod kullanılır.
        int expectedTenth = Math.floorMod((oddSum * 7) - evenSum, 10);
        if (digits[9] != expectedTenth) {
            return false;
        }

        int expectedEleventh = (oddSum + evenSum + digits[9]) % 10;
        return digits[10] == expectedEleventh;
    }

    private void addViolation(ConstraintValidatorContext context, String property, String message) {
        context.buildConstraintViolationWithTemplate(message)
                .addPropertyNode(property)
                .addConstraintViolation();
    }

    private String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
