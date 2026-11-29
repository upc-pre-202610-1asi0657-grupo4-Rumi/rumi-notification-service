package com.rumi.notification.infrastructure.email;

import com.rumi.notification.domain.model.AlertSeverity;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Objects;

/**
 * rumi.alerts.*: the link to the alert in the app, which alerts are emailed and the pace of the dispatcher.
 *
 * @param appUrl   page of the frontend that shows an alert; the email links to {@code <appUrl>/<alert id>}
 * @param email    which alerts are emailed
 * @param dispatch how the dispatcher sends them
 */
@ConfigurationProperties(prefix = "rumi.alerts")
public record AlertEmailProperties(String appUrl, Email email, Dispatch dispatch) {

    public AlertEmailProperties {
        appUrl = appUrl == null || appUrl.isBlank() ? "http://localhost:4200/alerts" : appUrl;
        email = Objects.requireNonNullElseGet(email, () -> new Email(null, null));
        dispatch = Objects.requireNonNullElseGet(dispatch, () -> new Dispatch(true, null, 0, 0, null, null));
    }

    /**
     * @param minSeverity the lowest severity that is emailed
     * @param maxDelay    an email still pending this long after the alert is skipped
     */
    public record Email(AlertSeverity minSeverity, Duration maxDelay) {

        public Email {
            minSeverity = Objects.requireNonNullElse(minSeverity, AlertSeverity.HIGH);
            maxDelay = Objects.requireNonNullElse(maxDelay, Duration.ofHours(1));
        }
    }

    /**
     * @param enabled        runs the scheduled dispatcher; tests turn it off and call it directly
     * @param interval       pause between two runs
     * @param batchSize      dispatches locked and sent per run
     * @param maxAttempts    attempts per dispatch for failures that retrying can fix
     * @param initialBackoff wait after the first failure; it doubles on each failure up to maxBackoff
     */
    public record Dispatch(boolean enabled, Duration interval, int batchSize, int maxAttempts,
                           Duration initialBackoff, Duration maxBackoff) {

        public Dispatch {
            interval = Objects.requireNonNullElse(interval, Duration.ofSeconds(1));
            batchSize = batchSize > 0 ? batchSize : 20;
            maxAttempts = maxAttempts > 0 ? maxAttempts : 5;
            initialBackoff = Objects.requireNonNullElse(initialBackoff, Duration.ofSeconds(5));
            maxBackoff = Objects.requireNonNullElse(maxBackoff, Duration.ofMinutes(5));
        }
    }
}
