package com.eyyupcankat.ticketreservation.payment.config;

/**
 * Iyzico ödeme geçidi istemcisinin hangi çalışma modunda etkinleştirileceğini belirleyen
 * yapılandırma enum'ıdır.
 *
 * <p><b>Mimari Rolü:</b>
 * {@code application.yaml} içindeki {@code iyzico.mode} özelliğine bağlanır ve
 * Dependency Inversion Principle (DIP) kapsamında {@code PaymentClient} arayüzünün hangi
 * somut implementasyonunun Spring konteynerine kaydedileceğini kontrol eder:
 * <ul>
 *   <li>{@link #MOCK}: Gerçek dış ağ çağrısı yapmadan deterministik test/geliştirme davranışları
 *       sunan sahte (mock) ödeme istemcisini devreye alır.</li>
 *   <li>{@link #LIVE}: Gerçek Iyzico Sandbox veya Production REST API'sine HTTP çağrısı yapan
 *       canlı ödeme istemcisini devreye alır. Bu modda tüm kimlik bilgileri zorunludur.</li>
 * </ul>
 */
public enum IyzicoMode {

    /**
     * Yerel geliştirme ve otomatik test ortamları için harici ağ bağımlılığı olmadan çalışan mod.
     */
    MOCK,

    /**
     * Gerçek Iyzico REST API (Sandbox veya Production) uç noktalarıyla haberleşen canlı mod.
     */
    LIVE
}
