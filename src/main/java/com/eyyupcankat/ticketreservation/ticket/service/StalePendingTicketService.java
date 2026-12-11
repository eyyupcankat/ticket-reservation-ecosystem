package com.eyyupcankat.ticketreservation.ticket.service;

/**
 * Uzun süredir {@code PENDING} (beklemede) statüsünde takılı kalmış zombi bilet kayıtlarını
 * tespit edip güvenli biçimde temizleyen servis sözleşmesi (DIP - Dependency Inversion Principle).
 *
 * <p><b>Mimarideki Rolü:</b>
 * <ul>
 *   <li><b>3 Fazlı Saga Güvenlik Ağı:</b> Satın alma akışında Faz 1'de {@code PENDING} olarak açılan
 *       bir bilet, Faz 2 (Iyzico ödeme çağrısı) sırasında JVM/pod çökmesi (SIGKILL/OOM) veya ağ
 *       kopması yaşanırsa sonsuza kadar {@code PENDING} kalabilir ve koltuk üzerindeki
 *       {@code uk_tickets_active_seat} benzersiz indeksini kilitleyebilir. Bu servis, belirlenen
 *       zaman aşımı (varsayılan 15 dakika) sonrasında zombi kayıtları {@code CANCELLED} statüsüne çeker.</li>
 *   <li><b>Hayalet Çekim Görünürlüğü (Ghost Charge Visibility):</b> Pod çökerken Iyzico tarafında
 *       kart çekimi tamamlanmış olabileceği için, iptal edilen her zombi bilet için aynı kısa
 *       veritabanı transaction'ı içinde {@code PaymentCompensationFailedEvent} Outbox alarmı üretilerek
 *       finans/operasyon ekibinin manuel mutabakat yapması sağlanır.</li>
 * </ul>
 */
public interface StalePendingTicketService {

    /**
     * Zaman aşımı eşiğini geçmiş tüm {@code PENDING} bilet kayıtlarını Keyset Pagination
     * ile parti (batch) bazlı tarar; her kaydı izole kısa bir transaction içinde {@code CANCELLED}
     * statüsüne çeker ve hayalet çekim mutabakat alarmını Outbox tablosuna yazar.
     *
     * <p><b>Hata İzolasyonu:</b> Tek bir kaydın işlenmesinde oluşan hata (poison-pill) diğer
     * kayıtların ve sonraki batch'lerin temizlenmesini durdurmaz.
     *
     * @return başarıyla {@code CANCELLED} statüsüne çekilen zombi {@code PENDING} bilet sayısı
     */
    int cleanupStalePendingTickets();
}
