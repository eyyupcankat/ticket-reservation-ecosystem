package com.eyyupcankat.ticketreservation.event.state;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import lombok.extern.slf4j.Slf4j;

/**
 * Etkinliğin taslak (DRAFT) halinde olduğunu belirten somut durum sınıfı.
 *
 * <p><b>İşleyiş ve Geçiş Kuralları:</b>
 * <ul>
 *   <li>{@link #publish(Event)}: Taslak etkinlik yayına açılır → {@link PublishedEventState}.</li>
 *   <li>{@link #cancel(Event, String)}: Taslak etkinlik doğrudan iptal edilebilir → {@link CancelledEventState}.</li>
 *   <li>Geçersiz İşlemler: Taslak etkinlik doğrudan askıya alınamaz (suspend), devam ettirilemez (resume)
 *       veya tamamlandı olarak mühürlenemez (complete). Bu durumlarda fail-secure olarak
 *       {@link MessageType#INVALID_EVENT_STATE_TRANSITION} fırlatılır.</li>
 * </ul>
 */
@Slf4j
public class DraftEventState implements EventState {

    @Override
    public void publish(Event event) {
        log.info("Event [id={}] transitioning from DRAFT to PUBLISHED", event.getId());
        event.transitionTo(new PublishedEventState());
    }

    @Override
    public void suspend(Event event, String reason) {
        log.warn("Fail-Secure: Cannot suspend DRAFT event [id={}]. Reason=[{}]", event.getId(), reason);
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.SUSPENDED);
    }

    @Override
    public void resume(Event event) {
        log.warn("Fail-Secure: Cannot resume DRAFT event [id={}]", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.PUBLISHED);
    }

    @Override
    public void cancel(Event event, String reason) {
        log.info("Event [id={}] cancelled from DRAFT. Reason=[{}]", event.getId(), reason);
        event.transitionTo(new CancelledEventState());
    }

    @Override
    public void complete(Event event) {
        log.warn("Fail-Secure: Cannot complete DRAFT event [id={}]", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.COMPLETED);
    }

    @Override
    public EventStatus getStatus() {
        return EventStatus.DRAFT;
    }
}

