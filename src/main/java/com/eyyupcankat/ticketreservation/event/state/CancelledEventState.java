package com.eyyupcankat.ticketreservation.event.state;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import lombok.extern.slf4j.Slf4j;

/**
 * Etkinliğin kalıcı olarak iptal edildiğini temsil eden terminal/değişmez (Immutable) somut durum sınıfı (CANCELLED).
 *
 * <p><b>İşleyiş ve Geçiş Kuralları:</b>
 * <ul>
 *   <li>İptal edilmiş bir etkinlik hiçbir şekilde tekrar aktife alınamaz, askıya alınamaz veya tamamlanamaz.</li>
 *   <li>Tüm geçiş girişimlerinde fail-secure olarak {@link MessageType#INVALID_EVENT_STATE_TRANSITION} fırlatılır.</li>
 * </ul>
 */
@Slf4j
public class CancelledEventState implements EventState {

    @Override
    public void publish(Event event) {
        log.warn("Fail-Secure: Cannot publish CANCELLED event [id={}]", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.PUBLISHED);
    }

    @Override
    public void suspend(Event event, String reason) {
        log.warn("Fail-Secure: Cannot suspend CANCELLED event [id={}]", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.SUSPENDED);
    }

    @Override
    public void resume(Event event) {
        log.warn("Fail-Secure: Cannot resume CANCELLED event [id={}]", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.PUBLISHED);
    }

    @Override
    public void cancel(Event event, String reason) {
        log.warn("Fail-Secure: Event [id={}] is already CANCELLED", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.CANCELLED);
    }

    @Override
    public void complete(Event event) {
        log.warn("Fail-Secure: Cannot complete CANCELLED event [id={}]", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.COMPLETED);
    }

    @Override
    public EventStatus getStatus() {
        return EventStatus.CANCELLED;
    }
}

