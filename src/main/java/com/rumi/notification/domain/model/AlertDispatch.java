package com.rumi.notification.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One alert to deliver to one member of the building through one channel (today EMAIL; T7 adds PUSH). It is
 * created PENDING in the transaction that raises the alert and ends SENT, FAILED, UNKNOWN or SKIPPED. One dispatch
 * per alert, user and channel: that is the idempotency key, so an alert never reaches a user twice through the same
 * channel. It never holds the address: the dispatcher reads it from the recipients when it sends.
 * <p>
 * The time from the alert to {@code sentAt} is the delivery time of QA-01.
 */
public final class AlertDispatch {

    public static final int MAX_ERROR_LENGTH = 200;

    private final UUID id;
    private final UUID alertId;
    private final UUID buildingId;
    private final UUID userId;
    private final DispatchChannel channel;
    private final Instant createdAt;
    private DispatchStatus status;
    private int attempts;
    private Instant nextAttemptAt;
    private String providerMessageId;
    private String lastError;
    private Instant sentAt;

    @SuppressWarnings("java:S107")
    public AlertDispatch(UUID id, UUID alertId, UUID buildingId, UUID userId, DispatchChannel channel,
                         DispatchStatus status, int attempts, Instant nextAttemptAt, String providerMessageId,
                         String lastError, Instant createdAt, Instant sentAt) {
        this.id = Objects.requireNonNull(id, "Dispatch id is required");
        this.alertId = Objects.requireNonNull(alertId, "Alert id is required");
        this.buildingId = Objects.requireNonNull(buildingId, "Building id is required");
        this.userId = Objects.requireNonNull(userId, "User id is required");
        this.channel = Objects.requireNonNull(channel, "Channel is required");
        this.status = Objects.requireNonNull(status, "Status is required");
        this.attempts = attempts;
        this.nextAttemptAt = Objects.requireNonNull(nextAttemptAt, "Next attempt time is required");
        this.providerMessageId = providerMessageId;
        this.lastError = lastError;
        this.createdAt = Objects.requireNonNull(createdAt, "Creation time is required");
        this.sentAt = sentAt;
    }

    /** A new dispatch, due at once. */
    public static AlertDispatch pending(UUID id, Alert alert, UUID userId, DispatchChannel channel, Instant now) {
        return new AlertDispatch(id, alert.getId(), alert.getBuildingId(), userId, channel, DispatchStatus.PENDING,
                0, now, null, null, now, null);
    }

    /** The key that makes the provider call idempotent: {@code alert:<alert id>:<user id>}. */
    public String idempotencyKey() {
        return "alert:" + alertId + ":" + userId;
    }

    public void markSent(String providerMessageId, Instant now) {
        requirePending();
        this.attempts++;
        this.status = DispatchStatus.SENT;
        this.providerMessageId = providerMessageId;
        this.lastError = null;
        this.sentAt = now;
    }

    /**
     * Records a failure that retrying can fix. The next attempt waits {@code initialBackoff}, doubled on each
     * failure up to {@code maxBackoff}; after {@code maxAttempts} the dispatch is FAILED.
     */
    public void recordTransientFailure(String error, Instant now, int maxAttempts, Duration initialBackoff,
                                       Duration maxBackoff) {
        requirePending();
        this.attempts++;
        this.lastError = truncate(error);
        if (attempts >= maxAttempts) {
            this.status = DispatchStatus.FAILED;
            return;
        }
        Duration delay = initialBackoff.multipliedBy(1L << Math.min(attempts - 1, 30));
        this.nextAttemptAt = now.plus(delay.compareTo(maxBackoff) > 0 ? maxBackoff : delay);
    }

    /** The provider refused the message for good (for example, a rejected address). */
    public void fail(String error) {
        requirePending();
        this.attempts++;
        this.status = DispatchStatus.FAILED;
        this.lastError = truncate(error);
    }

    /** The provider may have taken the message (a timeout after sending it): not retried, so it never goes twice. */
    public void markUnknown(String error) {
        requirePending();
        this.attempts++;
        this.status = DispatchStatus.UNKNOWN;
        this.lastError = truncate(error);
    }

    /** Not sent, and never will be: the recipient left the building, or the alert is too old to be useful. */
    public void skip(String reason) {
        requirePending();
        this.status = DispatchStatus.SKIPPED;
        this.lastError = truncate(reason);
    }

    private void requirePending() {
        if (status != DispatchStatus.PENDING) {
            throw new IllegalStateException("Dispatch " + id + " is " + status + ", not PENDING");
        }
    }

    private static String truncate(String text) {
        return text == null || text.length() <= MAX_ERROR_LENGTH ? text : text.substring(0, MAX_ERROR_LENGTH);
    }

    public UUID getId() {
        return id;
    }

    public UUID getAlertId() {
        return alertId;
    }

    public UUID getBuildingId() {
        return buildingId;
    }

    public UUID getUserId() {
        return userId;
    }

    public DispatchChannel getChannel() {
        return channel;
    }

    public DispatchStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public String getProviderMessageId() {
        return providerMessageId;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }
}
