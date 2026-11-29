package com.rumi.notification.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One alert to deliver to one member of the building through one channel: EMAIL (one per member), PUSH (one per
 * device of the member, {@code deviceId}) or SMS (one per member with an alert phone). It is created PENDING in the transaction that raises the alert and ends
 * SENT, FAILED, UNKNOWN or SKIPPED. One dispatch per alert, user, channel and device: that is the idempotency key, so
 * an alert never reaches a user twice through the same channel and device. It never holds the address, the phone
 * nor the token: the dispatcher reads them from the recipients and the devices when it sends.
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
    private final UUID deviceId;
    private final Instant createdAt;
    private DispatchStatus status;
    private int attempts;
    private Instant nextAttemptAt;
    private String providerMessageId;
    private String lastError;
    private Instant sentAt;

    @SuppressWarnings("java:S107")
    public AlertDispatch(UUID id, UUID alertId, UUID buildingId, UUID userId, DispatchChannel channel,
                         UUID deviceId, DispatchStatus status, int attempts, Instant nextAttemptAt,
                         String providerMessageId, String lastError, Instant createdAt, Instant sentAt) {
        this.id = Objects.requireNonNull(id, "Dispatch id is required");
        this.alertId = Objects.requireNonNull(alertId, "Alert id is required");
        this.buildingId = Objects.requireNonNull(buildingId, "Building id is required");
        this.userId = Objects.requireNonNull(userId, "User id is required");
        this.channel = Objects.requireNonNull(channel, "Channel is required");
        if ((channel == DispatchChannel.PUSH) != (deviceId != null)) {
            throw new IllegalArgumentException("A push dispatch needs a device, and only a push dispatch has one");
        }
        this.deviceId = deviceId;
        this.status = Objects.requireNonNull(status, "Status is required");
        this.attempts = attempts;
        this.nextAttemptAt = Objects.requireNonNull(nextAttemptAt, "Next attempt time is required");
        this.providerMessageId = providerMessageId;
        this.lastError = lastError;
        this.createdAt = Objects.requireNonNull(createdAt, "Creation time is required");
        this.sentAt = sentAt;
    }

    /** A new email dispatch, due at once. */
    public static AlertDispatch pendingEmail(UUID id, Alert alert, UUID userId, Instant now) {
        return new AlertDispatch(id, alert.getId(), alert.getBuildingId(), userId, DispatchChannel.EMAIL, null,
                DispatchStatus.PENDING, 0, now, null, null, now, null);
    }

    /** A new push dispatch to one device of the user, due at once. */
    public static AlertDispatch pendingPush(UUID id, Alert alert, UUID userId, UUID deviceId, Instant now) {
        return new AlertDispatch(id, alert.getId(), alert.getBuildingId(), userId, DispatchChannel.PUSH,
                Objects.requireNonNull(deviceId, "Device id is required"), DispatchStatus.PENDING, 0, now, null,
                null, now, null);
    }

    /** A new SMS dispatch, due at once. */
    public static AlertDispatch pendingSms(UUID id, Alert alert, UUID userId, Instant now) {
        return new AlertDispatch(id, alert.getId(), alert.getBuildingId(), userId, DispatchChannel.SMS, null,
                DispatchStatus.PENDING, 0, now, null, null, now, null);
    }

    /**
     * An SMS that is not sent because of a cap on cost, recorded as SKIPPED so that the history shows who did not
     * get it and why.
     */
    public static AlertDispatch skippedSms(UUID id, Alert alert, UUID userId, String reason, Instant now) {
        return new AlertDispatch(id, alert.getId(), alert.getBuildingId(), userId, DispatchChannel.SMS, null,
                DispatchStatus.SKIPPED, 0, now, null, truncate(reason), now, null);
    }

    /**
     * The key that makes the provider call idempotent: {@code alert:<alert id>:<user id>} for an email, with
     * {@code :<device id>} for a push and {@code :sms} for an SMS.
     */
    public String idempotencyKey() {
        String suffix = channel == DispatchChannel.SMS ? ":sms" : deviceId == null ? "" : ":" + deviceId;
        return "alert:" + alertId + ":" + userId + suffix;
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
        recordTransientFailure(error, now, maxAttempts, initialBackoff, maxBackoff, null);
    }

    /**
     * Same, but waiting at least {@code retryAfter} when the provider asked for it (a Retry-After header).
     */
    public void recordTransientFailure(String error, Instant now, int maxAttempts, Duration initialBackoff,
                                       Duration maxBackoff, Duration retryAfter) {
        requirePending();
        this.attempts++;
        this.lastError = truncate(error);
        if (attempts >= maxAttempts) {
            this.status = DispatchStatus.FAILED;
            return;
        }
        Duration delay = initialBackoff.multipliedBy(1L << Math.min(attempts - 1, 30));
        delay = delay.compareTo(maxBackoff) > 0 ? maxBackoff : delay;
        if (retryAfter != null && retryAfter.compareTo(delay) > 0) {
            delay = retryAfter;
        }
        this.nextAttemptAt = now.plus(delay);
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

    /**
     * Not sent, and never will be: the recipient left the building, the device is gone, or the alert is too old to
     * be useful.
     */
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

    /** The device of a push dispatch; null for an email. */
    public UUID getDeviceId() {
        return deviceId;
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
