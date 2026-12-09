package com.eyyupcankat.ticketreservation.common.idempotency.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Finansal ve kritik mutasyon uçlarında (ör. bilet satın alma, iade) ağ kopması veya
 * çift tıklama kaynaklı mükerrer işlem yürütülmesini engelleyen AOP idempotency anotasyonu.
 *
 * <p>İşaretlenen Controller metodu çalıştırılmadan önce {@code Idempotency-Key} HTTP başlığı
 * üzerinden Redis tabanlı atomik durum denetimi yapılır.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Idempotent {

    /**
     * İsteğe bağlı özel anahtar öneki veya SpEL ifadesi.
     * Boş bırakıldığında HTTP metod, URI ve kullanıcı kapsamı otomatik eklenir.
     *
     * @return özel anahtar öneki
     */
    String key() default "";

    /**
     * Idempotency kaydının Redis üzerinde saklanacağı süre (milisaniye cinsinden).
     * Varsayılan değer 120.000 ms (2 dakika).
     *
     * @return TTL süresi (ms)
     */
    long expireTimeMs() default 120_000L;
}
