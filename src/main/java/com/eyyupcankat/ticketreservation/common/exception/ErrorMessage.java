package com.eyyupcankat.ticketreservation.common.exception;

public class ErrorMessage {

    private final MessageType messageType;
    private final String formattedMessage;

    public ErrorMessage(MessageType messageType, Object... args) {
        this.messageType = messageType;
        this.formattedMessage = (args == null || args.length == 0)
                ? messageType.getMessage()
                : String.format(messageType.getMessage(), args);
    }

    public MessageType getMessageType() {
        return messageType;
    }

    public String getFormattedMessage() {
        return formattedMessage;
    }
}
