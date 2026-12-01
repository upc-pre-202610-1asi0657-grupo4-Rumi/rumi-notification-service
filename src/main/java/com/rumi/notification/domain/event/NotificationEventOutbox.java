package com.rumi.notification.domain.event;

/**
 * Transactional outbox of the Notification events (T10b, same pattern as rumi-iam-service). {@code add} must run in
 * the same transaction that changes the alert: either both are stored or neither is. A relay publishes the stored
 * events afterwards to rumi.notification.events.
 */
public interface NotificationEventOutbox {

    void add(AlertAcknowledged event);

    void add(AlertResolved event);

    void add(PlatformSmsSent event);
}
