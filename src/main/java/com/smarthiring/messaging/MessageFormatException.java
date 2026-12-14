package com.smarthiring.messaging;

/** A Kafka message cannot be read. Retrying will not help, so a consumer sends it to the dead-letter topic. */
public class MessageFormatException extends RuntimeException {
    public MessageFormatException(String message) {
        super(message);
    }

    public MessageFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}
