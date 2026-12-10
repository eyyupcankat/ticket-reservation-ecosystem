package com.eyyupcankat.ticketreservation.notification.email;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * Gerçek SMTP sunucusunun devre dışı olduğu yerel geliştirme ve test ortamları için
 * {@link EmailSenderService} arayüzünün log tabanlı varsayılan implementasyonu.
 *
 * <p><b>Koşullu Yükleme ({@code @ConditionalOnProperty}):</b>
 * {@code app.mail.enabled} özelliği {@code false} olduğunda veya hiç tanımlanmadığında
 * ({@code matchIfMissing = true}) aktifleşir. Prodüksiyon ortamında gerçek e-posta gönderici
 * bean tanımlandığında bu sınıf otomatik olarak devre dışı kalır.
 *
 * <p><b>Güvenlik ve Gizlilik (Log Maskeleme):</b>
 * {@link #sendEmail(String, String, String)} metodu, OTP kodu gibi hassas verilerin
 * log dosyalarına düz metin (plaintext) olarak sızmasını önlemek amacıyla yalnızca alıcı
 * ({@code to}) ve konu ({@code subject}) bilgilerini loglar; e-posta gövdesini ({@code body})
 * kesinlikle loglamaz.
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "app.mail.enabled", havingValue = "false", matchIfMissing = true)
public class LoggingEmailSenderService implements EmailSenderService {

    private final String adminEmail;

    /**
     * Yapılandırılmış yönetici e-posta adresiyle servis örneğini oluşturur.
     *
     * @param adminEmail yönetici uyarılarının yönlendirileceği e-posta adresi
     */
    public LoggingEmailSenderService(
            @Value("${app.notification.admin-email:admin@ticketreservation.local}") String adminEmail) {
        this.adminEmail = adminEmail;
    }

    /**
     * E-posta gönderimini simüle ederek yalnızca alıcı ve konu bilgisini loglar.
     *
     * <p>Güvenlik gereği {@code body} parametresi (OTP kodları veya hassas bilet/ödeme
     * verileri içerebileceğinden) log çıktısına dahil edilmez.
     *
     * @param to      alıcının e-posta adresi
     * @param subject e-posta konu başlığı
     * @param body    e-posta gövdesi (güvenlik nedeniyle loglanmaz)
     */
    @Override
    public void sendEmail(String to, String subject, String body) {
        // Hassas içerik (örn. plaintext OTP) log sızıntısını önlemek için body alanı kasıtlı olarak loglanmaz.
        log.info("[MAIL-LOG] Email dispatched to='{}', subject='{}'", to, subject);
    }

    /**
     * Yönetici uyarı e-postasını {@code adminEmail} alıcısı, konu ve detay gövdesiyle loglar.
     *
     * @param subject uyarı konu başlığı
     * @param body    sistem yöneticisine iletilecek olay özeti
     */
    @Override
    public void sendAdminAlert(String subject, String body) {
        log.warn("[ADMIN-ALERT-LOG] Alert dispatched to='{}', subject='{}', body='{}'",
                adminEmail, subject, body);
    }
}
