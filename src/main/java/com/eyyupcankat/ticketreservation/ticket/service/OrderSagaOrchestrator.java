package com.eyyupcankat.ticketreservation.ticket.service;

import com.eyyupcankat.ticketreservation.ticket.dto.TicketPurchaseRequestDto;
import com.eyyupcankat.ticketreservation.ticket.dto.TicketResponseDto;

/**
 * Bilet satın alma sürecini 3 fazlı Saga Orkestrasyon deseniyle (Prepare -&gt; Charge -&gt; Finalize/Compensate)
 * yöneten servis arayüzü (Dependency Inversion Principle - DIP).
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * <ul>
 *   <li><b>Kilit ve Transaction Açlığını Önleme (Zero Lock/TX Starvation):</b> Harici ödeme ağ geçidi
 *       (Iyzico) çağrılarının veritabanı bağlantısı ({@code @Transactional}) ve Redisson dağıtık kilidi
 *       ({@code lock:seat:{seatId}}) dışında yürütülmesini koordine eder.</li>
 *   <li><b>Bağımlılık Tersine Çevirme (DIP):</b> {@link TicketServiceImpl} gibi üst katman servisler
 *       somut Saga implementasyonuna değil, yalnızca bu sözleşmeye bağımlı olur.</li>
 *   <li><b>Dağıtık Tutarlılık ve Telafi (Saga Compensation):</b> Ödeme alındıktan sonra koltuk/bilet
 *       kesinleştirme adımında hata oluşması durumunda otomatik iade (refund) ve gerekirse kritik
 *       telafi hatası outbox kaydı üretilmesini garanti eder.</li>
 * </ul>
 */
public interface OrderSagaOrchestrator {

    /**
     * Verilen bilet satın alma isteğini 3 fazlı Saga akışı üzerinden güvenli biçimde gerçekleştirir.
     *
     * <p><b>Yürütme Akışı:</b>
     * <ol>
     *   <li><b>Faz 1 (Prepare):</b> Kısa dağıtık kilit ve {@code REQUIRES_NEW} transaction içinde
     *       yetki, organizatör KYC, koltuk kilidi ve dinamik fiyat doğrulanır; {@code PENDING} bilet açılır.</li>
     *   <li><b>Faz 2 (Charge):</b> Kilit ve transaction tamamen serbest bırakıldıktan sonra harici
     *       ödeme sağlayıcısından tahsilat alınır.</li>
     *   <li><b>Faz 3a/3b (Finalize / Compensate):</b> Tahsilat başarılıysa bilet {@code COMPLETED},
     *       koltuk {@code SOLD} yapılır ve Outbox olayı kaydedilir; kesinleştirme başarısız olursa
     *       kilit dışında otomatik telafi iadesi (compensation refund) tetiklenir.</li>
     * </ol>
     *
     * @param requestDto satın alma isteği (kullanıcı, koltuk, etkinlik, kart token'ı ve para birimi)
     * @return başarıyla kesinleştirilen biletin detaylı yanıt DTO'su
     */
    TicketResponseDto purchaseTicket(TicketPurchaseRequestDto requestDto);
}
