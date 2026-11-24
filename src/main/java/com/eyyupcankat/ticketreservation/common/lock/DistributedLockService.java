package com.eyyupcankat.ticketreservation.common.lock;

import java.util.function.Supplier;

/**
 * Dağıtık kilit (Distributed Lock) yönetim sözleşmesi (Interface).
 *
 * <p><b>Mimari Amacı:</b>
 * Yüksek eşzamanlı sistemlerde aynı kaynağa (örneğin aynı koltuğa, aynı bakiye veya sipariş işlemine)
 * birden fazla iş parçacığı (thread) veya bağımsız sunucu örneği (node/pod) tarafından eşzamanlı müdahale
 * edilmesini engellemek için Redis tabanlı dağıtık kilit operasyonlarını soyutlar (DIP - Dependency Inversion Principle).
 */
public interface DistributedLockService {

    /**
     * Belirtilen anahtar için dağıtık kilidi almayı dener.
     *
     * @param lockKey     Kilitlenecek kaynağın tekil anahtarı (örn: "lock:seat:{seatId}").
     * @param waitTimeMs  Kilidi almak için en fazla beklenilecek süre (milisaniye cinsinden).
     * @param leaseTimeMs Kilit alındıktan sonra otomatik serbest bırakılma süresi (milisaniye cinsinden).
     * @return Kilit başarıyla alındıysa {@code true}, süre aşımında alınamadıysa {@code false}.
     */
    boolean tryLock(String lockKey, long waitTimeMs, long leaseTimeMs);

    /**
     * Belirtilen anahtara ait kilidi serbest bırakır.
     * Yalnızca kilidi elinde bulunduran iş parçacığı tarafından güvenli şekilde bırakılabilir (Fail-secure).
     *
     * @param lockKey Serbest bırakılacak kaynağın tekil anahtarı.
     */
    void unlock(String lockKey);

    /**
     * Kritik bir iş mantığını dağıtık kilit güvencesi altında çalıştırır ve sonucunu döner.
     * Kilit belirlenen sürede alınamazsa {@link com.eyyupcankat.ticketreservation.common.exception.BaseException}
     * fırlatır. İşlem başarılı da olsa hata da alsa {@code finally} bloğunda kilit daima serbest bırakılır.
     *
     * @param <T>         Çalıştırılan görevin dönüş tipi.
     * @param lockKey     Kilitlenecek kaynağın tekil anahtarı.
     * @param waitTimeMs  Kilidi almak için beklenecek maksimum süre (ms).
     * @param leaseTimeMs Kilit tutulma süresi (ms).
     * @param task        Kilit altında yürütülecek iş mantığı (Supplier).
     * @return Görevin ürettiği sonuç değeri.
     */
    <T> T executeWithLock(String lockKey, long waitTimeMs, long leaseTimeMs, Supplier<T> task);

    /**
     * Geriye değer döndürmeyen (void) kritik bir iş mantığını dağıtık kilit altında çalıştırır.
     *
     * @param lockKey     Kilitlenecek kaynağın tekil anahtarı.
     * @param waitTimeMs  Kilidi almak için beklenecek maksimum süre (ms).
     * @param leaseTimeMs Kilit tutulma süresi (ms).
     * @param task        Kilit altında yürütülecek iş mantığı (Runnable).
     */
    void executeWithLock(String lockKey, long waitTimeMs, long leaseTimeMs, Runnable task);
}
