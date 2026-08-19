package com.eyyupcankat.ticketreservation.common.exception;

public class BaseException extends RuntimeException {

    private final MessageType messageType;
    private final ErrorMessage errorMessage;

    public BaseException(MessageType messageType) {
        this(new ErrorMessage(messageType));
    }

    public BaseException(MessageType messageType, Object... args) {
        this(new ErrorMessage(messageType, args));
    }

    public BaseException(ErrorMessage errorMessage) {
        super(errorMessage.getFormattedMessage());
        this.messageType = errorMessage.getMessageType();
        this.errorMessage = errorMessage;
    }

    public MessageType getMessageType() { return messageType; }
    public ErrorMessage getErrorMessage() { return errorMessage; }
}
