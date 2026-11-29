package com.rumi.notification.domain.service;

import java.util.Objects;

/**
 * An email was not delivered. The outcome tells the caller what to do:
 * <ul>
 *   <li>{@link Outcome#TRANSIENT}: the provider did not take the message (connection refused, throttling,
 *       a 4xx SMTP reply or a 5xx of SES); retrying later can work and cannot duplicate it.</li>
 *   <li>{@link Outcome#PERMANENT}: the provider rejected the message (unverified sender, rejected address,
 *       suspended account); retrying gives the same answer.</li>
 *   <li>{@link Outcome#UNKNOWN}: the message may have been taken (for example, a timeout after it was sent);
 *       retrying could deliver it twice, so it is not retried.</li>
 * </ul>
 * The reason is short and never holds an address, a body or a link.
 */
public class EmailSendException extends RuntimeException {

    public enum Outcome { TRANSIENT, PERMANENT, UNKNOWN }

    private final Outcome outcome;

    public EmailSendException(Outcome outcome, String reason, Throwable cause) {
        super(reason, cause);
        this.outcome = Objects.requireNonNull(outcome, "Outcome is required");
    }

    public Outcome outcome() {
        return outcome;
    }
}
