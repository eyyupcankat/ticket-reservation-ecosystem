package com.eyyupcankat.ticketreservation.common.security.handler;

import com.eyyupcankat.ticketreservation.common.exception.ApiError;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.LocalDateTime;

/**
 * Kimliği doğrulanmamış (unauthenticated / anonim) kullanıcılar korumalı bir REST ucuna
 * erişmeye çalıştığında tetiklenen kurumsal kimlik doğrulama giriş noktası (Authentication Entry Point).
 *
 * <p><b>Bu Sınıf Neden Var ve Nasıl Çalışır?</b>
 * <ul>
 *   <li><b>Stateless REST Uyumluluğu:</b> Geleneksel web uygulamalarında Spring Security, giriş yapmamış
 *       kullanıcıyı HTML login formuna ({@code /login}) yönlendirir (Redirect). Ancak bir REST API ekosisteminde
 *       istemciler (Mobil, React, Next.js veya Mikroservisler) JSON formatında yapılandırılmış hata bekler.</li>
 *   <li><b>Standart ApiError Dönüşümü:</b> Spring'in varsayılan boş veya HTML hata sayfası yerine,
 *       tüm sistemde ortak kullanılan {@link ApiError} nesnesi üretilir.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuthEntryPointJwt implements AuthenticationEntryPoint {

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
     * Korumalı bir uç noktaya geçersiz/eksik kimlikle erişilmeye çalışıldığında Spring Security tarafından çağrılır.
     *
     * <p><b>commence() Metodu Ne İş Yapar?</b>
     * 'Commence' kelime anlamı olarak 'başlatmak' demektir. İstemciye bir kimlik doğrulama meydan okuması
     * (Authentication Challenge) başlatır. REST mimarisinde bu metot:
     * <ol>
     *   <li>HTTP yanıt kodunu <b>401 Unauthorized</b> olarak ayarlar.</li>
     *   <li>Yanıt başlığını {@code application/json;charset=UTF-8} olarak belirler.</li>
     *   <li>{@link MessageType#UNAUTHORIZED} (kod: 1006) detaylarını içeren {@link ApiError} gövdesini
     *       {@link ObjectMapper} ile JSON'a serileştirip HTTP yanıt akışına (response stream) yazar.</li>
     * </ol>
     *
     * @param request       Yetkisiz erişimin gerçekleştiği HTTP isteği
     * @param response      İstemciye döndürülecek HTTP yanıt nesnesi
     * @param authException Spring Security tarafından fırlatılan kimlik doğrulama istisnası
     * @throws IOException Yanıt akışına yazma sırasında oluşabilecek I/O hatası
     */
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        log.warn("Unauthorized REST access attempt on path [{}]: {}", request.getRequestURI(), authException.getMessage());

        MessageType messageType = MessageType.UNAUTHORIZED;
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
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.getWriter().write(objectMapper.writeValueAsString(apiError));
    }
}
