package com.rumi.notification.application;

import com.rumi.notification.domain.event.AlertAcknowledged;
import com.rumi.notification.domain.event.AlertResolved;
import com.rumi.notification.domain.event.NotificationEventOutbox;
import com.rumi.notification.domain.event.PlatformSmsSent;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the events added to the outbox, in order, so a test can check what each operation announces.
 */
public class RecordingNotificationEventOutbox implements NotificationEventOutbox {

    final List<Object> events = new ArrayList<>();

    @Override
    public void add(AlertAcknowledged event) {
        events.add(event);
    }

    @Override
    public void add(AlertResolved event) {
        events.add(event);
    }

    @Override
    public void add(PlatformSmsSent event) {
        events.add(event);
    }
}
