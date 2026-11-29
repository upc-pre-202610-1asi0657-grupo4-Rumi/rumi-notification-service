package com.rumi.notification.infrastructure.dispatch;

import com.rumi.notification.domain.model.AlertSeverity;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Objects;

/**
 * rumi.alerts.*: the link to the alert in the app, which alerts go by email and by push, and the pace of each
 * dispatcher.
 *
 * @param appUrl   page of the frontend that shows an alert; emails and pushes link to {@code <appUrl>/<alert id>}
 * @param email    which alerts are emailed
 * @param push     which alerts are pushed
 * @param dispatch how the dispatchers send them (rumi.alerts.dispatch.* for email, rumi.alerts.dispatch.push.* for
 *                 push)
 */
@ConfigurationProperties(prefix = "rumi.alerts")
public record AlertProperties(String appUrl, Channel email, Channel push, Dispatch dispatch) {

    public AlertProperties {
        appUrl = appUrl == null || appUrl.isBlank() ? "http://localhost:4200/alerts" : appUrl;
        email = Objects.requireNonNullElseGet(email, () -> new Channel(null, null));
        push = Objects.requireNonNullElseGet(push, () -> new Channel(null, null));
        dispatch = Objects.requireNonNullElseGet(dispatch, () -> new Dispatch(true, null, 0, 0, null, null, null));
    }

    /**
     * @param minSeverity the lowest severity that goes through the channel
     * @param maxDelay    a dispatch still pending this long after the alert is skipped
     */
    public record Channel(AlertSeverity minSeverity, Duration maxDelay) {

        public Channel {
            minSeverity = Objects.requireNonNullElse(minSeverity, AlertSeverity.HIGH);
            maxDelay = Objects.requireNonNullElse(maxDelay, Duration.ofHours(1));
        }
    }

    /**
     * The email dispatcher, and its push counterpart in {@code push}.
     *
     * @param enabled        runs the scheduled email dispatcher; tests turn it off and call it directly
     * @param interval       pause between two runs
     * @param batchSize      dispatches locked and sent per run
     * @param maxAttempts    attempts per dispatch for failures that retrying can fix
     * @param initialBackoff wait after the first failure; it doubles on each failure up to maxBackoff
     * @param push           the push dispatcher: faster and with bigger batches
     */
    public record Dispatch(boolean enabled, Duration interval, int batchSize, int maxAttempts,
                           Duration initialBackoff, Duration maxBackoff, Pace push) {

        public Dispatch {
            interval = Objects.requireNonNullElse(interval, Duration.ofSeconds(1));
            batchSize = batchSize > 0 ? batchSize : 20;
            maxAttempts = maxAttempts > 0 ? maxAttempts : 5;
            initialBackoff = Objects.requireNonNullElse(initialBackoff, Duration.ofSeconds(5));
            maxBackoff = Objects.requireNonNullElse(maxBackoff, Duration.ofMinutes(5));
            push = Objects.requireNonNullElseGet(push, () -> new Pace(true, null, 0, 0, null, null));
        }
    }

    /** Same settings as {@link Dispatch}, for the push dispatcher. */
    public record Pace(boolean enabled, Duration interval, int batchSize, int maxAttempts,
                       Duration initialBackoff, Duration maxBackoff) {

        public Pace {
            interval = Objects.requireNonNullElse(interval, Duration.ofMillis(500));
            batchSize = batchSize > 0 ? batchSize : 100;
            maxAttempts = maxAttempts > 0 ? maxAttempts : 5;
            initialBackoff = Objects.requireNonNullElse(initialBackoff, Duration.ofSeconds(2));
            maxBackoff = Objects.requireNonNullElse(maxBackoff, Duration.ofMinutes(1));
        }
    }
}
