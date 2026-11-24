package com.eyyupcankat.ticketreservation.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Spring Task Scheduling altyapısını aktif eden konfigürasyon sınıfı.
 *
 * <p><b>Mimarideki Rolü:</b>
 * Arka planda periyodik olarak çalışacak asenkron çöp toplayıcı poller
 * (örneğin süresi dolmuş koltuk kilitlerini serbest bırakan {@code SeatLockExpirationScheduler}
 * veya Outbox mesajlarını yayımlayan servisler) için {@link EnableScheduling} özelliğini açar.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
