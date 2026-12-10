package com.eyyupcankat.ticketreservation.ticket.dto;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Bilet iade (refund) talebi için veri transfer nesnesi (DTO).
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * <ul>
 *   <li>Kullanıcı veya yöneticinin başlattığı asenkron bilet iade koreografisinde yalnızca isteğe bağlı
 *       iade gerekçesini ({@code reason}) taşımak amacıyla kullanılır.</li>
 *   <li><b>Güvenlik ve Tutar Bütünlüğü:</b> İade tutarı, para birimi, kullanıcı kimliği ve işlem
 *       referansları istemciden alınmaz; servis katmanı bu değerleri veritabanındaki bilet kaydından
 *       ve kimlik doğrulama bağlamından (JWT) güvenli biçimde okur.</li>
 * </ul>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RefundRequestDto {

    /**
     * İade talebinin isteğe bağlı açıklaması/gerekçesi (en fazla 500 karakter).
     * Boş veya {@code null} gönderilebilir; gönderildiğinde hem Iyzico iade çağrısına hem de
     * denetim/olay yüküne ({@code TicketRefundRequestedEventPayload}) aktarılır.
     */
    @Size(max = 500, message = "Refund reason must not exceed 500 characters")
    private String reason;
}
