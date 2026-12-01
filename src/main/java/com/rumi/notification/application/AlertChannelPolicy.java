package com.rumi.notification.application;

import com.rumi.notification.domain.model.AlertSeverity;

import java.time.Duration;
import java.util.Objects;

/**
 * Which alerts go through one channel (email or push) and how their dispatches are retried.
 *
 * @param minSeverity    the lowest severity that goes through the channel (HIGH: HIGH and CRITICAL)
 * @param maxDelay       a dispatch still pending this long after the alert was raised is skipped: an emergency
 *                       message that arrives hours late confuses more than it helps (the alert stays in the app)
 * @param maxAttempts    attempts per dispatch, the first one included, for failures that retrying can fix
 * @param initialBackoff wait after the first failure; it doubles on each failure up to maxBackoff
 */
public record AlertChannelPolicy(AlertSeverity minSeverity, Duration maxDelay, int maxAttempts,
                                 Duration initialBackoff, Duration maxBackoff) {

    public AlertChannelPolicy {
        Objects.requireNonNull(minSeverity, "Minimum severity is required");
        Objects.requireNonNull(maxDelay, "Maximum delay is required");
        Objects.requireNonNull(initialBackoff, "Initial backoff is required");
        Objects.requireNonNull(maxBackoff, "Maximum backoff is required");
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("Maximum attempts must be at least 1");
        }
    }

    public boolean covers(AlertSeverity severity) {
        return severity.compareTo(minSeverity) >= 0;
    }
}
