package com.eyyupcankat.ticketreservation.event.state;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import lombok.extern.slf4j.Slf4j;

/**
 * Etkinliğin güvenlik incelemesi, dolandırıcılık şüphesi veya admin kararıyla askıya alındığını
 * belirten somut durum sınıfı (SUSPENDED).
 *
 * <p><b>İşleyiş ve Geçiş Kuralları:</b>
 * <ul>
 *   <li>Bilet satışı kesinlikle engellenir.</li>
 *   <li>{@link #resume(Event)}: İnceleme sonucunda sorun görülmezse admin tarafından tekrar yayına alınır → {@link PublishedEventState}.</li>
 *   <li>{@link #cancel(Event, String)}: Sahtecilik veya iptal kararı verilirse kalıcı iptal edilir → {@link CancelledEventState}.</li>
 *   <li>Geçersiz İşlemler: Askıdaki bir etkinlik doğrudan publish edilemez, tekrar suspend edilemez veya complete edilemez.
 *       Bu durumlarda fail-secure olarak {@link MessageType#INVALID_EVENT_STATE_TRANSITION} fırlatılır.</li>
 * </ul>
 */
@Slf4j
public class SuspendedEventState implements EventState {

    @Override
    public void publish(Event event) {
        log.warn("Fail-Secure: Cannot directly publish SUSPENDED event [id={}]. Use resume() via Admin authority", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.PUBLISHED);
    }

    @Override
    public void suspend(Event event, String reason) {
        log.warn("Fail-Secure: Event [id={}] is already SUSPENDED", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.SUSPENDED);
    }

    @Override
    public void resume(Event event) {
        log.info("Event [id={}] is resumed by admin authority, transitioning to PUBLISHED", event.getId());
        event.transitionTo(new PublishedEventState());
    }

    @Override
    public void cancel(Event event, String reason) {
        log.info("SUSPENDED event [id={}] cancelled. Reason=[{}]", event.getId(), reason);
        event.transitionTo(new CancelledEventState());
    }

    @Override
    public void complete(Event event) {
        log.warn("Fail-Secure: Cannot complete SUSPENDED event [id={}]", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.COMPLETED);
    }

    @Override
    public EventStatus getStatus() {
        return EventStatus.SUSPENDED;
    }
}

