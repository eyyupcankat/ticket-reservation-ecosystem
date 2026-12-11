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
     * 1. <b>O(1) Fast-Fail:</b> Redis'teki {@code hold:seat:{seatId}} anahtarı okunur; başka bir kullanıcı
     *    tarafından tutuluyorsa dağıtık mutex ve veritabanına gitmeden anında {@code 409 Conflict} fırlatılır.
     * 2. {@code lock:seat:{seatId}} anahtarı ile Redisson dağıtık mutex'i alınır.
     * 3. Koltuk veritabanından çekilir ve tembel süre aşımı (Lazy Expiration) kontrolü yapılır (DB = Source of Truth).
     * 4. Koltuk AVAILABLE ise durumu State Pattern ile LOCKED yapılır, veritabanına
     *    {@code locked_by = userId} ve {@code lock_expires_at = NOW() + 10 dakika} yazılır.
     * 5. Redis'e {@code hold:seat:{seatId}} anahtarı 10 dakikalık TTL ile kaydedilir.
     * 6. Mutex serbest bırakılır ve güncel koltuk DTO'su dönülür.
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
     * Belirtilen koltuğa ait Redis geçici kilit anahtarını ({@code hold:seat:{seatId}}) merkezi olarak siler.
     *
     * <p><b>Mimarideki Rolü ve Neden Var?</b>
     * <ul>
     *   <li><b>Merkezi Önbellek Temizliği (SRP &amp; DIP):</b> Koltuk durumunu değiştiren diğer servisler
     *       ({@code SeatServiceImpl}, {@code TicketServiceImpl}) doğrudan {@code RedissonClient} veya
     *       Redis anahtar öneklerini bilmek zorunda kalmaz; yalnızca bu arayüz metodunu çağırır.</li>
     *   <li><b>Bayat Kilit (Stale Hold) Koruması:</b> Satın alma, bilet iptali veya yönetici blokajı sonrası
     *       Redis'te kalan bir {@code hold:seat:{seatId}} anahtarının O(1) Fast-Fail kontrolünde hatalı
     *       redde (false-positive 409) yol açmasını engeller.</li>
     *   <li><b>Fail-Closed (Güvenli Hata) Stratejisi:</b> Redis erişim hatası ({@code RedisException})
     *       yutulmadan yukarı fırlatılır; böylece {@code @Transactional} çağıran servisler veritabanı
     *       işlemini geri alarak (rollback) DB ile Redis arasında tutarsızlık (split-brain) oluşmasını önler.</li>
     * </ul>
     *
     * @param seatId Redis hold anahtarı silinecek koltuğun UUID'si
     * @throws com.eyyupcankat.ticketreservation.common.exception.BaseException {@code seatId} null ise
     * @throws org.redisson.client.RedisException Redis silme işlemi başarısız olursa (Fail-Closed)
     */
    void evictHoldKey(UUID seatId);

    /**
     * Belirtilen koltuğa ait Redis geçici kilit anahtarının ({@code hold:seat:{seatId}}) süresini (TTL)
     * kullanıcı kimliği ile güncelleyerek uzatır.
     *
     * <p><b>Mimarideki Rolü ve Neden Var?</b>
     * <ul>
     *   <li><b>Satın Alma Saga'sı Faz 1 Tolerans Uzatması:</b> Kullanıcının koltuk kilidinin bitmesine
     *       2 dakikadan az süre kaldığında ödeme çağrısı (Faz 2) sürerken kilidin erken düşmesini ve
     *       başka bir kullanıcının koltuğu devralmasını önlemek için DB {@code lockExpiresAt} uzatmasıyla
     *       senkron şekilde Redis TTL süresini de uzatır.</li>
     *   <li><b>Fail-Closed (Güvenli Hata) Stratejisi:</b> Geçersiz parametrelerde {@code BaseException},
     *       Redis kesintilerinde {@code RedisException} yutulmadan yukarı fırlatılır.</li>
     * </ul>
     *
     * @param seatId     Redis hold anahtarı uzatılacak koltuğun UUID'si
     * @param userId     kilidin sahibi olan kullanıcının UUID'si
     * @param ttlSeconds yeni yaşam süresi (saniye cinsinden, pozitif olmalı)
     * @throws com.eyyupcankat.ticketreservation.common.exception.BaseException parametreler null veya {@code ttlSeconds <= 0} ise
     * @throws org.redisson.client.RedisException Redis yazma işlemi başarısız olursa (Fail-Closed)
     */
    void extendHoldKey(UUID seatId, UUID userId, long ttlSeconds);

    /**
     * Süresi dolmuş geçici kilitleri sayfalı batch'ler halinde sorgulayıp AVAILABLE durumuna geri döndürür.
     * {@link com.eyyupcankat.ticketreservation.seat.scheduler.SeatLockExpirationScheduler} tarafından
     * periyodik olarak çağrılır.
     *
     * @return serbest bırakılan koltuk sayısı
     */
    int releaseExpiredLocks();
}
