package com.rumi.notification.domain.service;

import java.util.Objects;

/**
 * An SMS was not delivered. The outcome tells the caller what to do:
 * <ul>
 *   <li>{@link Outcome#TRANSIENT}: the provider did not take the message (no connection, throttling, an error of the
 *       provider); retrying later can work and cannot duplicate it.</li>
 *   <li>{@link Outcome#PERMANENT}: the provider rejected the message (an unverified or opted-out number, a blocked
 *       country, an invalid number, the spend limit reached, missing permissions); retrying gives the same answer.</li>
 *   <li>{@link Outcome#UNKNOWN}: the message may have been taken (a timeout after it was sent); the provider has no
 *       idempotency key, so retrying could send it twice and it is not retried.</li>
 * </ul>
 * The reason is short and never holds the number or the text.
 */
public class SmsSendException extends RuntimeException {

    public enum Outcome { TRANSIENT, PERMANENT, UNKNOWN }

    private final Outcome outcome;

    public SmsSendException(Outcome outcome, String reason, Throwable cause) {
        super(reason, cause);
        this.outcome = Objects.requireNonNull(outcome, "Outcome is required");
    }

    public Outcome outcome() {
        return outcome;
    }
}
