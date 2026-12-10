package com.eyyupcankat.ticketreservation.notification.email;

/**
 * Sistem genelinde e-posta bildirimleri ve yönetici (Admin) uyarılarının gönderimini soyutlayan servis arayüzü.
 *
 * <p><b>Mimari Prensipler (SOLID - DIP &amp; OCP):</b>
 * <ul>
 *   <li><b>Bağımlılıkların Tersine Çevrilmesi (DIP):</b> Kafka consumer sınıfları ve iş katmanı servisleri,
 *       somut SMTP veya loglama implementasyonlarına değil doğrudan bu arayüze bağımlıdır.</li>
 *   <li><b>Açık/Kapalı Prensibi (OCP):</b> Geliştirme/test ortamlarında {@link LoggingEmailSenderService},
 *       prodüksiyon ortamlarında ise gerçek bir SMTP/API sağlayıcısı ({@code app.mail.enabled=true})
 *       mevcut tüketici kodlarında hiçbir değişiklik yapmadan devreye alınabilir.</li>
 * </ul>
 */
public interface EmailSenderService {

    /**
     * Belirtilen alıcıya e-posta bildirimi gönderir.
     *
     * <p>Güvenlik Notu: Bu metot OTP kodları veya hassas doğrulama bağlantıları içerebileceğinden,
     * implementasyonlar e-posta gövdesini ({@code body}) düz metin olarak loglamaktan kaçınmalıdır.
     *
     * @param to      alıcının e-posta adresi
     * @param subject e-posta konu başlığı
     * @param body    e-posta içeriği
     */
    void sendEmail(String to, String subject, String body);

    /**
     * Kritik sistem olayları (örn. ödeme telafi/compensation hatası, yüksek iade dalgası) için
     * yapılandırılmış sistem yöneticisi adresine acil durum uyarısı gönderir.
     *
     * @param subject uyarı konu başlığı
     * @param body    uyarı detay metni
     */
    void sendAdminAlert(String subject, String body);
}
