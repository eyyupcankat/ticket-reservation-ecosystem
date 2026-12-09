package com.eyyupcankat.ticketreservation.payment.util;

import java.util.Locale;

/**
 * KVKK (6698 sayılı Kişisel Verilerin Korunması Kanunu) uyumluluğu için hassas kimlik ve
 * banka hesap verilerini maskeleyen yardımcı (utility) sınıftır.
 *
 * <p><b>Mimarideki Rolü ve Güvenlik İlkesi:</b>
 * <ul>
 *   <li>Organizatör KYC sürecinde alınan TCKN, VKN ve IBAN bilgileri yalnızca anlık doğrulama
 *       ve Iyzico alt üye işyeri kaydı sırasında bellekte işlenir; veritabanında veya uygulama
 *       loglarında hiçbir zaman ham (plaintext) olarak saklanmaz.</li>
 *   <li>Bu sınıf, yalnızca kullanıcı profilinde gösterim ve denetim (audit) amaçlı kullanılmak
 *       üzere geri döndürülemez biçimde maskelenmiş temsiller üretir.</li>
 * </ul>
 */
public final class SensitiveDataMasker {

    private static final int IDENTITY_VISIBLE_SUFFIX_LENGTH = 4;
    private static final int IBAN_VISIBLE_PREFIX_LENGTH = 2;
    private static final int IBAN_VISIBLE_SUFFIX_LENGTH = 2;
    private static final int IBAN_GROUP_SIZE = 4;

    private SensitiveDataMasker() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * TCKN (11 hane) veya VKN (10 hane) gibi kimlik numaralarını son 4 hanesi görünür kalacak
     * şekilde maskeler (örn. {@code *******1234} veya {@code ******1234}).
     *
     * <p><b>Kenar Durumlar:</b>
     * <ul>
     *   <li>Girdi {@code null} veya boş ise {@link IllegalArgumentException} fırlatır.</li>
     *   <li>Uzunluk 4 veya daha az ise hiçbir karakteri açıkta bırakmamak için tamamını
     *       {@code *} ile maskeler (fail-secure).</li>
     * </ul>
     *
     * @param raw Ham TCKN veya VKN değeri (asla loglanmaz)
     * @return Son 4 hanesi açık, kalan kısmı {@code *} ile maskelenmiş kimlik metni
     * @throws IllegalArgumentException {@code raw} {@code null} veya boş ise
     */
    public static String maskIdentity(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Identity value must not be null or blank");
        }

        String trimmed = raw.trim();
        int length = trimmed.length();
        if (length <= IDENTITY_VISIBLE_SUFFIX_LENGTH) {
            return "*".repeat(length);
        }

        int maskedLength = length - IDENTITY_VISIBLE_SUFFIX_LENGTH;
        return "*".repeat(maskedLength) + trimmed.substring(maskedLength);
    }

    /**
     * Ham IBAN değerindeki tüm boşlukları temizler, büyük harfe çevirir ve yalnızca ülke kodu
     * (ilk 2 karakter) ile son 2 hanesi görünür kalacak şekilde 4'erli gruplar hâlinde maskeler
     * (örn. {@code TR** **** **** **** **** **** 34}).
     *
     * <p><b>Kenar Durumlar:</b>
     * <ul>
     *   <li>Girdi {@code null} veya boşluklar temizlendikten sonra boş ise
     *       {@link IllegalArgumentException} fırlatır.</li>
     *   <li>Uzunluk 4 veya daha az ise tamamını {@code *} ile maskeler.</li>
     * </ul>
     *
     * @param rawIban Ham IBAN metni (boşluklu veya boşluksuz; asla loglanmaz)
     * @return Boşlukları normalize edilmiş ve 4'erli bloklarla maskelenmiş IBAN metni
     * @throws IllegalArgumentException {@code rawIban} {@code null} veya boş ise
     */
    public static String maskIban(String rawIban) {
        if (rawIban == null || rawIban.isBlank()) {
            throw new IllegalArgumentException("IBAN must not be null or blank");
        }

        String normalized = rawIban.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
        int length = normalized.length();
        if (length <= IBAN_VISIBLE_PREFIX_LENGTH + IBAN_VISIBLE_SUFFIX_LENGTH) {
            return "*".repeat(length);
        }

        String prefix = normalized.substring(0, IBAN_VISIBLE_PREFIX_LENGTH);
        String suffix = normalized.substring(length - IBAN_VISIBLE_SUFFIX_LENGTH);
        int maskedMiddleLength = length - IBAN_VISIBLE_PREFIX_LENGTH - IBAN_VISIBLE_SUFFIX_LENGTH;
        String compactMasked = prefix + "*".repeat(maskedMiddleLength) + suffix;

        StringBuilder grouped = new StringBuilder(compactMasked.length() + compactMasked.length() / IBAN_GROUP_SIZE);
        for (int i = 0; i < compactMasked.length(); i++) {
            if (i > 0 && i % IBAN_GROUP_SIZE == 0) {
                grouped.append(' ');
            }
            grouped.append(compactMasked.charAt(i));
        }
        return grouped.toString();
    }
}
