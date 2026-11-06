package com.eyyupcankat.ticketreservation.common.security.handler;

import com.eyyupcankat.ticketreservation.common.exception.ApiError;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.LocalDateTime;

/**
 * Kimliği başarıyla doğrulanmış (authenticated) ancak erişmek istediği kaynağa
 * rol/yetki seviyesi yetmeyen kullanıcılar için çalışan erişim engelleme işleyicisi (Access Denied Handler).
 *
 * <p><b>401 Unauthorized ile 403 Forbidden Arasındaki Kritik Fark:</b>
 * <ul>
 *   <li><b>401 Unauthorized (AuthEntryPoint):</b> "Kim olduğunu bilmiyorum veya kimlik kanıtın (token) geçersiz."</li>
 *   <li><b>403 Forbidden (AccessDeniedHandler):</b> "Kim olduğunu biliyorum (örn: USER rolündesin),
 *       ancak bu işlemi yalnızca ADMIN rolü yapabilir; bu kaynağa yetkin yok!"</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CustomAccessDeniedHandler implements AccessDeniedHandler {

    private static final String HOST_NAME;

    static {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            host = "UNKNOWN";
        }
        HOST_NAME = host;
    }

    private final ObjectMapper objectMapper;

    /**
     * RBAC / yetki denetimi başarısız olduğunda Spring Security tarafından tetiklenir.
     *
     * <p><b>handle() Metodu Ne İş Yapar?</b>
     * <ol>
     *   <li>Güvenlik ihlalini denetim (audit) loglarına {@code WARN} seviyesinde kaydeder.</li>
     *   <li>HTTP durum kodunu <b>403 Forbidden</b> olarak belirler.</li>
     *   <li>{@link MessageType#ACCESS_DENIED} (kod: 1005) mesajı ile kurumsal {@link ApiError} nesnesi oluşturur.</li>
     *   <li>Hata gövdesini JSON olarak HTTP yanıt akışına yazar.</li>
     * </ol>
     *
     * @param request               Erişimin reddedildiği HTTP isteği
     * @param response              İstemciye gönderilecek HTTP yanıtı
     * @param accessDeniedException Yetki yetersizliği istisnası
     * @throws IOException Yanıt yazılırken oluşabilecek I/O hatası
     */
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        log.warn("Access denied on path [{}] for user: {}", request.getRequestURI(), accessDeniedException.getMessage());

        MessageType messageType = MessageType.ACCESS_DENIED;
        ApiError<String> apiError = ApiError.<String>builder()
                .status(messageType.getHttpStatus().value())
                .errorCode(messageType.getCode())
                .message(messageType.getMessage())
                .path(request.getRequestURI())
                .timestamp(LocalDateTime.now())
                .hostName(HOST_NAME)
                .build();

        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.getWriter().write(objectMapper.writeValueAsString(apiError));
    }
}
