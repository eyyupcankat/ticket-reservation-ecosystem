package com.eyyupcankat.ticketreservation.payment.enums;

/**
 * Bilet satışından elde edilen gelirin organizatöre aktarılma (Escrow / Hakediş) durumunu temsil eder.
 * Platform, bilet bedelini etkinlik gerçekleşene veya onay verilene kadar emanet (escrow) hesabında tutar.
 */
public enum PayoutStatus {

    /**
     * Ödeme başarıyla alınmış ancak organizatör hakedişi henüz onaylanmamıştır; tutar emanette (escrow) bekletilmektedir.
     */
    HELD,

    /**
     * Emanet (escrow) onayı verilmiş ve organizatör net tutarının aktarımı ödeme sağlayıcısı nezdinde onaylanmıştır.
     */
    APPROVED,

    /**
     * İhtilaf, dolandırıcılık şüphesi veya yönetici müdahalesi nedeniyle organizatöre hakediş aktarımı dondurulmuştur.
     */
    FROZEN,

    /**
     * Bilet iade edildiği için organizatör hakedişi iptal edilmiş ve tutar alıcıya geri ödenmiştir.
     */
    REFUNDED
}
