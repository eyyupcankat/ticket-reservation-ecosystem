package com.eyyupcankat.ticketreservation.event.state;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import lombok.extern.slf4j.Slf4j;

/**
 * Etkinliğin canlıda ve bilet satışına açık olduğunu belirten somut durum sınıfı (PUBLISHED).
 *
 * <p><b>İşleyiş ve Geçiş Kuralları:</b>
 * <ul>
 *   <li>{@link #suspend(Event, String)}: Fraud veya idari müdahaleyle askıya alınır → {@link SuspendedEventState}.</li>
 *   <li>{@link #cancel(Event, String)}: Mücbir sebep veya organizatör kararıyla iptal edilir → {@link CancelledEventState}.</li>
 *   <li>{@link #complete(Event)}: Etkinlik zamanı geçip başarıyla bittiğinde tamamlanır → {@link CompletedEventState}.</li>
 *   <li>Geçersiz İşlemler: Zaten yayında olan etkinlik tekrar yayınlanamaz veya resume edilemez.
 *       Bu durumlarda fail-secure olarak {@link MessageType#INVALID_EVENT_STATE_TRANSITION} fırlatılır.</li>
 * </ul>
 */
@Slf4j
public class PublishedEventState implements EventState {

    @Override
    public void publish(Event event) {
        log.warn("Fail-Secure: Event [id={}] is already PUBLISHED", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.PUBLISHED);
    }

    @Override
    public void suspend(Event event, String reason) {
        log.warn("Event [id={}] is being SUSPENDED. Reason=[{}]", event.getId(), reason);
        event.transitionTo(new SuspendedEventState());
    }

    @Override
    public void resume(Event event) {
        log.warn("Fail-Secure: Event [id={}] is already PUBLISHED and cannot be resumed", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.PUBLISHED);
    }

    @Override
    public void cancel(Event event, String reason) {
        log.info("Event [id={}] is being CANCELLED from PUBLISHED. Reason=[{}]", event.getId(), reason);
        event.transitionTo(new CancelledEventState());
    }

    @Override
    public void complete(Event event) {
        log.info("Event [id={}] is COMPLETED successfully", event.getId());
        event.transitionTo(new CompletedEventState());
    }

    @Override
    public EventStatus getStatus() {
        return EventStatus.PUBLISHED;
    }
}

