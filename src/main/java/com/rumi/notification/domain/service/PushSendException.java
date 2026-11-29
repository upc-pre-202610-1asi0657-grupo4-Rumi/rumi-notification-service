package com.rumi.notification.domain.service;

import java.time.Duration;
import java.util.Objects;

/**
 * A push was not delivered to the provider. The outcome tells the caller what to do, as for emails:
 * <ul>
 *   <li>{@link Outcome#TRANSIENT}: retrying later can work (quota, provider unavailable, no
 *       connection); {@link #retryAfter()} is the wait the provider asked for, if any;</li>
 *   <li>{@link Outcome#PERMANENT}: retrying gives the same answer;</li>
 *   <li>{@link Outcome#UNKNOWN}: the provider may have the message (timeout after sending it);
 *       not retried so that it never arrives twice.</li>
 * </ul>
 * {@link #tokenRejected()} says that the device token is no longer valid (unregistered, of another sender, or not a
 * token at all): the device should be forgotten. The reason is short and never holds the token.
 */
public class PushSendException extends RuntimeException {

    public enum Outcome { TRANSIENT, PERMANENT, UNKNOWN }

    private final Outcome outcome;
    private final boolean tokenRejected;
    private final Duration retryAfter;

    public PushSendException(Outcome outcome, String reason, boolean tokenRejected,
                             Duration retryAfter) {
        super(reason);
        this.outcome = Objects.requireNonNull(outcome, "Outcome is required");
        this.tokenRejected = tokenRejected;
        this.retryAfter = retryAfter;
    }

    public Outcome outcome() {
        return outcome;
    }

    public boolean tokenRejected() {
        return tokenRejected;
    }

    /** The wait the provider asked for (Retry-After), or null. */
    public Duration retryAfter() {
        return retryAfter;
    }
}
