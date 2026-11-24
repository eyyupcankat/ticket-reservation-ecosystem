package com.eyyupcankat.ticketreservation.seat.service;

import com.eyyupcankat.ticketreservation.seat.dto.SeatResponseDto;

import java.util.UUID;

/**
 * Koltuk geçici kilitleme (Hold Lock), kilit açma (Unlock) ve zaman aşımı (Timeout/Release)
 * operasyonlarını yöneten servis arayüzü (Tek Sorumluluk İlkesi - SRP).
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * <ul>
 *   <li><b>İki Kademeli Kilit Stratejisi (Two-Tier Lock):</b>
 *       Kısa süreli anlık yarışları önleyen Redis Mutex (`lock:seat:{seatId}`) ile
 *       10 dakikalık iş rezervasyon kilidini (`hold:seat:{seatId}`) koordine eder.</li>
 *   <li><b>Tembel Süre Aşımı (Lazy Expiration Check):</b>
 *       Arka plan poller'ını beklemeden, kilit süresi dolmuş bir koltuğu milisaniye
 *       hassasiyetinde boşa çıkarıp yeni kullanıcıya tahsis eder.</li>
 *   <li><b>Sahiplik Güvencesi:</b>
 *       Kilit yalnızca kilitleyen kullanıcı veya sistem yöneticisi (ADMIN) tarafından
 *       manuel açılabilir.</li>
 * </ul>
 */
public interface SeatLockService {

    /**
     * Belirtilen koltuğu kullanıcı adına 10 dakikalığına (600 saniye) geçici rezerve eder (Hold Lock).
     *
     * <p>İş Akışı:
     * 1. {@code lock:seat:{seatId}} anahtarı ile Redisson dağıtık mutex'i alınır.
     * 2. Koltuk veritabanından çekilir ve tembel süre aşımı (Lazy Expiration) kontrolü yapılır.
     * 3. Koltuk AVAILABLE ise durumu State Pattern ile LOCKED yapılır, veritabanına
     *    {@code locked_by = userId} ve {@code lock_expires_at = NOW() + 10 dakika} yazılır.
     * 4. Redis'e {@code hold:seat:{seatId}} anahtarı 10 dakikalık TTL ile kaydedilir.
     * 5. Mutex serbest bırakılır ve güncel koltuk DTO'su dönülür.
     *
     * @param seatId kilitlenecek koltuğun UUID'si
     * @param userId kilitleyen aktif kullanıcının UUID'si
     * @return güncellenmiş koltuk bilgisi (DTO)
     */
    SeatResponseDto lockSeat(UUID seatId, UUID userId);

    /**
     * Kullanıcının ödeme adımından vazgeçmesi veya ADMIN müdahalesi durumunda kilidi serbest bırakır.
     *
     * @param seatId  kilidi açılacak koltuğun UUID'si
     * @param userId  işlemi talep eden kullanıcının UUID'si
     * @param isAdmin talep eden kullanıcının ADMIN yetkisine sahip olup olmadığı
     * @return kilidi açılmış (AVAILABLE) koltuk bilgisi (DTO)
     */
    SeatResponseDto unlockSeat(UUID seatId, UUID userId, boolean isAdmin);

    /**
     * Süresi dolmuş geçici kilitleri toplu olarak sorgulayıp AVAILABLE durumuna geri döndürür.
     * {@link com.eyyupcankat.ticketreservation.seat.scheduler.SeatLockExpirationScheduler} tarafından
     * periyodik olarak çağrılır.
     *
     * @return serbest bırakılan koltuk sayısı
     */
    int releaseExpiredLocks();
}
