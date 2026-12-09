package com.eyyupcankat.ticketreservation.payment.enums;

/**
 * Iyzico Pazar Yeri (Marketplace) alt üye işyeri (Sub-Merchant) tüzel kişilik tiplerini temsil eder.
 * Organizatörlerin KYC (Müşterini Tanı) doğrulama ve hakediş aktarımı süreçlerinde kullanılır.
 */
public enum SubMerchantType {

    /**
     * Bireysel (şahıs) organizatör hesabı.
     */
    PERSONAL,

    /**
     * Şahıs şirketi (adi ortaklık / şahıs işletmesi) alt üye işyeri tipi.
     */
    PRIVATE_COMPANY,

    /**
     * Limited veya Anonim şirket alt üye işyeri tipi.
     */
    LIMITED_OR_JOINT_STOCK_COMPANY
}
