package com.eyyupcankat.ticketreservation.event.state;

import com.eyyupcankat.ticketreservation.common.exception.BaseException;
import com.eyyupcankat.ticketreservation.common.exception.MessageType;
import com.eyyupcankat.ticketreservation.event.entity.Event;
import com.eyyupcankat.ticketreservation.event.enums.EventStatus;
import lombok.extern.slf4j.Slf4j;

/**
 * Etkinliğin gerçekleşip başarıyla tamamlandığını temsil eden terminal/değişmez somut durum sınıfı (COMPLETED).
 *
 * <p><b>İşleyiş ve Geçiş Kuralları:</b>
 * <ul>
 *   <li>Tamamlanmış bir etkinlik hakediş ve settlement süreçleri için mühürlenmiştir.</li>
 *   <li>Artık yayınlanamaz, askıya alınamaz, iptal edilemez veya tekrar tamamlanamaz.</li>
 *   <li>Tüm durum değişikliği girişimlerinde fail-secure olarak {@link MessageType#INVALID_EVENT_STATE_TRANSITION} fırlatılır.</li>
 * </ul>
 */
@Slf4j
public class CompletedEventState implements EventState {

    @Override
    public void publish(Event event) {
        log.warn("Fail-Secure: Cannot publish COMPLETED event [id={}]", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.PUBLISHED);
    }

    @Override
    public void suspend(Event event, String reason) {
        log.warn("Fail-Secure: Cannot suspend COMPLETED event [id={}]", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.SUSPENDED);
    }

    @Override
    public void resume(Event event) {
        log.warn("Fail-Secure: Cannot resume COMPLETED event [id={}]", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.PUBLISHED);
    }

    @Override
    public void cancel(Event event, String reason) {
        log.warn("Fail-Secure: Cannot cancel already COMPLETED event [id={}]", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.CANCELLED);
    }

    @Override
    public void complete(Event event) {
        log.warn("Fail-Secure: Event [id={}] is already COMPLETED", event.getId());
        throw new BaseException(MessageType.INVALID_EVENT_STATE_TRANSITION, getStatus(), EventStatus.COMPLETED);
    }

    @Override
    public EventStatus getStatus() {
        return EventStatus.COMPLETED;
    }
}

