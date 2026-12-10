package com.eyyupcankat.ticketreservation.ticket.enums;

/**
 * Bilet yaşam döngüsü (lifecycle) durumlarını tanımlayan enum.
 *
 * <p><b>Mimarideki Rolü:</b>
 * Satın alma Saga'sı (3 fazlı sipariş akışı), turnike giriş kontrolü ve asenkron iade
 * süreçlerindeki bilet durum geçişlerini tip-güvenli (type-safe) şekilde ifade eder.
 */
public enum TicketStatus {

    /**
     * Faz 1'de oluşturulmuş, dış ödeme sağlayıcısından (Iyzico) onay bekleyen geçici bilet durumu.
     */
    PENDING,

    /**
     * Ödemesi başarıyla tamamlanmış ve geçerli QR kod hash'i üretilmiş aktif bilet durumu.
     */
    COMPLETED,

    /**
     * Ödeme başarısızlığı, zombi PENDING zaman aşımı veya kullanıcı iptali nedeniyle geçersiz kılınmış bilet durumu.
     */
    CANCELLED,

    /**
     * Etkinlik girişinde (turnike) QR kodu başarıyla okutularak kullanılmış bilet durumu.
     * Tekrar kullanım (double-entry) ve kullanım sonrası iade girişimlerini engellemek için kullanılır.
     */
    USED,

    /**
     * Kullanıcı iade talebi oluşturmuş, dış ödeme sağlayıcısında asenkron iade işlemi süren bilet durumu.
     */
    REFUND_PENDING,

    /**
     * Ödeme iadesi başarıyla tamamlanmış ve koltuğu yeniden satışa açılmış bilet durumu.
     */
    REFUNDED,

    /**
     * Ödeme sağlayıcısından kalıcı (4xx) red alınması veya iade sürecinde kurtarılamayan hata oluşması durumu.
     */
    REFUND_FAILED
}
