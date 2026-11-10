package com.eyyupcankat.ticketreservation.event.state;

import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;

/**
 * Etkinlik durum makinesi (Event Finite State Machine) arayüzü (State Pattern).
 *
 * <p><b>Mimarideki Rolü ve Neden Var?</b>
 * <ul>
 *   <li>Etkinlik yaşam döngüsünü (Draft, Published, Suspended, Cancelled, Completed)
 *       spagetti if-else bloklarından arındırarak sonlu durum makinesi prensibiyle yönetir.</li>
 *   <li>Geçersiz yaşam döngüsü geçişlerinde fail-secure olarak anında hata fırlatılmasını sağlar.</li>
 * </ul>
 */
public interface EventState {

    /**
     * Taslak halindeki etkinliği satışa ve yayına açar.
     *
     * @param event durumu güncellenecek etkinlik entity nesnesi
     */
    void publish(Event event);

    /**
     * Güvenlik veya şüpheli durum tespiti (Fraud) gerekçesiyle etkinliği askıya alır.
     *
     * @param event  durumu güncellenecek etkinlik entity nesnesi
     * @param reason askıya alma gerekçesi
     */
    void suspend(Event event, String reason);

    /**
     * Askıdaki etkinliği admin incelemesi neticesinde tekrar yayına alır.
     *
     * @param event durumu güncellenecek etkinlik entity nesnesi
     */
    void resume(Event event);

    /**
     * Etkinliği iptal eder (Terminal duruma geçirir).
     *
     * @param event  durumu güncellenecek etkinlik entity nesnesi
     * @param reason iptal gerekçesi
     */
    void cancel(Event event, String reason);

    /**
     * Etkinliğin başarıyla tamamlandığını mühürler (Hakediş/Escrow sürecine hazırlar).
     *
     * @param event durumu güncellenecek etkinlik entity nesnesi
     */
    void complete(Event event);

    /**
     * Bu durum nesnesinin temsil ettiği {@link EventStatus} enum karşılığını döner.
     *
     * @return etkinlik durum enum değeri
     */
    EventStatus getStatus();
}

