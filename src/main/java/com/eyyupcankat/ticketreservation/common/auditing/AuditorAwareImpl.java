package com.eyyupcankat.ticketreservation.common.auditing;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import org.springframework.data.domain.AuditorAware;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Enterprise JPA Auditing denetçi sağlayıcısı (Auditor Provider).
 *
 * <p><b>Mimarideki Amacı ve Önemi:</b>
 * Veritabanına yazılan veya güncellenen her entity kaydında (User, Venue, Event, Seat, Ticket),
 * işlemi yapan kullanıcının kimliğini (e-posta adresini) Spring Data JPA altyapısına bildirir.
 * Böylece {@link com.eyyupcankat.ticketreservation.common.entity.BaseEntity} üzerindeki
 * {@code created_by} ve {@code last_modified_by} kolonları el yordamıyla değil, tamamen
 * deklaratif ve otomatik olarak mühürlenir.
 *
 * <p><b>Fail-Secure ve Denetim Ayrımı (Audit Separation):</b>
 * <ul>
 *   <li><b>Oturum Açmış Kullanıcı:</b> {@code authentication.getName()} üzerinden doğrulanmış e-posta döner.</li>
 *   <li><b>Anonim Dış İstekler:</b> {@link AnonymousAuthenticationToken} tespit edilirse,
 *       sistem kimliği ile dış anonim isteklerin karışmaması ve yetki yükseltme (privilege confusion)
 *       oluşmaması için {@value #ANONYMOUS_AUDITOR} döner.</li>
 *   <li><b>Sistem ve Arka Plan Görevleri:</b> Güvenlik bağlamı bulunmayan (null) dahili işlemler
 *       (ör. DataInitializer, cron görevleri, async event tüketicileri) için {@value #SYSTEM_AUDITOR} döner.</li>
 *   <li><b>Fail-Secure Kuralı:</b> Kimlik nesnesi mevcut ancak doğrulanmamışsa (unauthenticated)
 *       veya doğrulanmış kimliğin kullanıcı adı boş/hatalıysa sessizce varsayılan atanmaz;
 *       açık bir {@link BaseException} fırlatılarak güvenli tarafta kalınır (fail-closed).</li>
 * </ul>
 */
@Component("auditorAware")
public class AuditorAwareImpl implements AuditorAware<String> {

    /**
     * Güvenlik context'i bulunmayan dahili sistem görevleri (seeder, cron vb.) için denetçi adı.
     */
    public static final String SYSTEM_AUDITOR = "system";

    /**
     * Dış dünyadan gelen anonim / public istekler için denetçi adı.
     */
    public static final String ANONYMOUS_AUDITOR = "anonymous";

    /**
     * O anki thread context'indeki kimliği doğrulanmış kullanıcının e-posta adresini çözer.
     *
     * @return aktif kullanıcının e-posta adresi, anonim istek için "anonymous", dahili sistem için "system"
     * @throws BaseException kimlik doğrulanamadığında veya kimlik nesnesi bozuk/boş olduğunda
     */
    @Override
    public Optional<String> getCurrentAuditor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        // 1. Güvenlik bağlamı tamamen boşsa: Dahili sistem görevleri (DataInitializer, Scheduled Tasks vb.)
        if (authentication == null) {
            return Optional.of(SYSTEM_AUDITOR);
        }

        // 2. Dışarıdan gelen anonim istekler (Örn: Public endpointler, yeni kayıt akışları)
        if (authentication instanceof AnonymousAuthenticationToken) {
            return Optional.of(ANONYMOUS_AUDITOR);
        }

        // 3. Fail-Secure Denetimi: Kimlik nesnesi var ancak isAuthenticated false ise
        if (!authentication.isAuthenticated()) {
            throw new BaseException(MessageType.UNAUTHORIZED);
        }

        // 4. Fail-Secure Denetimi: Kimlik doğrulanmış ancak kullanıcı adı/e-postası boş veya corrupt ise
        String username = authentication.getName();
        if (username == null || username.trim().isEmpty()) {
            throw new BaseException(MessageType.INVALID_TOKEN, "Authenticated identity contains an empty or invalid username.");
        }

        return Optional.of(username.trim());
    }
}
