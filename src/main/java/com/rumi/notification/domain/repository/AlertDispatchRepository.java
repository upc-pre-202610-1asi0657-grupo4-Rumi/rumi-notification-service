package com.rumi.notification.domain.repository;

import com.rumi.notification.domain.model.AlertDispatch;
import com.rumi.notification.domain.model.DispatchChannel;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The dispatches of the alerts (alert_dispatches). One per alert, user, channel and device.
 */
public interface AlertDispatchRepository {

    /** Stores new PENDING dispatches. */
    void addAll(List<AlertDispatch> dispatches);

    /**
     * Locks the next PENDING dispatches of one channel whose attempt is due, oldest first. The rows stay locked until
     * the transaction of the caller ends, and dispatchers running in parallel skip them, so a dispatch is never sent
     * by two of them at once. Each channel has its own dispatcher, so emails waiting never delay a push.
     */
    List<AlertDispatch> lockNextDue(DispatchChannel channel, Instant now, int limit);

    /**
     * Takes the lock of the SMS budget until the transaction of the caller ends, then counts the SMS sent (SENT, or
     * UNKNOWN: they may have been sent) since {@code since}. Dispatchers of several instances take the lock one after
     * the other, so the hourly cap holds across instances.
     */
    int lockSmsBudgetAndCountSentSince(Instant since);

    /** Saves the new state of a dispatch returned by {@link #lockNextDue}. */
    void update(AlertDispatch dispatch);

    List<AlertDispatch> findByAlertId(UUID alertId);
}
