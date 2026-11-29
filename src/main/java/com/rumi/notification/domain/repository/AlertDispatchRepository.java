package com.rumi.notification.domain.repository;

import com.rumi.notification.domain.model.AlertDispatch;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The dispatches of the alerts (alert_dispatches). One per alert, user and channel.
 */
public interface AlertDispatchRepository {

    /** Stores new PENDING dispatches. */
    void addAll(List<AlertDispatch> dispatches);

    /**
     * Locks the next PENDING dispatches whose attempt is due, oldest first. The rows stay locked until the
     * transaction of the caller ends, and dispatchers running in parallel skip them, so a dispatch is never sent by
     * two of them at once.
     */
    List<AlertDispatch> lockNextDue(Instant now, int limit);

    /** Saves the new state of a dispatch returned by {@link #lockNextDue}. */
    void update(AlertDispatch dispatch);

    List<AlertDispatch> findByAlertId(UUID alertId);
}
