package com.rumi.notification.infrastructure.dispatch;

import com.rumi.notification.domain.model.AlertSeverity;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Objects;

/**
 * rumi.alerts.*: the link to the alert in the app, which alerts go by email, by push and by SMS, and the pace of each
 * dispatcher.
 *
 * @param appUrl   page of the frontend that shows an alert; emails and pushes link to {@code <appUrl>/<alert id>}
 * @param email    which alerts are emailed
 * @param push     which alerts are pushed
 * @param sms      which alerts go by SMS, and the caps on cost
 * @param dispatch how the dispatchers send them (rumi.alerts.dispatch.* for email, rumi.alerts.dispatch.push.* for
 *                 push, rumi.alerts.dispatch.sms.* for SMS)
 */
@ConfigurationProperties(prefix = "rumi.alerts")
public record AlertProperties(String appUrl, Channel email, Channel push, Sms sms, Dispatch dispatch) {

    public AlertProperties {
        appUrl = appUrl == null || appUrl.isBlank() ? "http://localhost:4200/alerts" : appUrl;
        email = Objects.requireNonNullElseGet(email, () -> new Channel(null, null));
        push = Objects.requireNonNullElseGet(push, () -> new Channel(null, null));
        sms = Objects.requireNonNullElseGet(sms, () -> new Sms(null, null, null, null));
        dispatch = Objects.requireNonNullElseGet(dispatch,
                () -> new Dispatch(true, null, 0, 0, null, null, null, null));
    }

    /**
     * The SMS channel: CRITICAL only by default (each SMS costs), and the caps that keep a bug from emptying the
     * balance.
     *
     * @param minSeverity the lowest severity that goes by SMS
     * @param maxDelay    an SMS still pending this long after the alert is skipped
     * @param maxPerAlert SMS per alert
     * @param maxPerHour  SMS per hour, across alerts and instances
     */
    public record Sms(AlertSeverity minSeverity, Duration maxDelay, Integer maxPerAlert, Integer maxPerHour) {

        public Sms {
            minSeverity = Objects.requireNonNullElse(minSeverity, AlertSeverity.CRITICAL);
            maxDelay = Objects.requireNonNullElse(maxDelay, Duration.ofHours(1));
            maxPerAlert = Objects.requireNonNullElse(maxPerAlert, 50);
            maxPerHour = Objects.requireNonNullElse(maxPerHour, 200);
        }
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
     * @param sms            the SMS dispatcher: small batches and few retries
     */
    public record Dispatch(boolean enabled, Duration interval, int batchSize, int maxAttempts,
                           Duration initialBackoff, Duration maxBackoff, Pace push, SmsPace sms) {

        public Dispatch {
            interval = Objects.requireNonNullElse(interval, Duration.ofSeconds(1));
            batchSize = batchSize > 0 ? batchSize : 20;
            maxAttempts = maxAttempts > 0 ? maxAttempts : 5;
            initialBackoff = Objects.requireNonNullElse(initialBackoff, Duration.ofSeconds(5));
            maxBackoff = Objects.requireNonNullElse(maxBackoff, Duration.ofMinutes(5));
            push = Objects.requireNonNullElseGet(push, () -> new Pace(true, null, 0, 0, null, null));
            sms = Objects.requireNonNullElseGet(sms, () -> new SmsPace(true, null, 0, 0, null, null));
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

    /** Same settings as {@link Dispatch}, for the SMS dispatcher, with its own defaults. */
    public record SmsPace(boolean enabled, Duration interval, int batchSize, int maxAttempts,
                          Duration initialBackoff, Duration maxBackoff) {

        public SmsPace {
            interval = Objects.requireNonNullElse(interval, Duration.ofSeconds(1));
            batchSize = batchSize > 0 ? batchSize : 20;
            maxAttempts = maxAttempts > 0 ? maxAttempts : 3;
            initialBackoff = Objects.requireNonNullElse(initialBackoff, Duration.ofSeconds(5));
            maxBackoff = Objects.requireNonNullElse(maxBackoff, Duration.ofMinutes(1));
        }
    }
}
