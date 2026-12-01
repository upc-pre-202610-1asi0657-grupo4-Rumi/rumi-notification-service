package com.rumi.notification.infrastructure.messaging.rabbitmq;

/**
 * The broker did not accept an outbox event; the relay retries it later.
 */
public class OutboxPublishException extends RuntimeException {

    public OutboxPublishException(String message) {
        super(message);
    }
}
