package com.rumi.notification.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A platform SMS (T10e): first a preview with the canonical text and the number of recipients, then, once a
 * PLATFORM_ADMIN confirms it with a reason, the send. The preview expires; it is sent at most once and only by the
 * one who asked for it. No phone is kept here: the numbers are read from the recipients when sending.
 */
public class PlatformSmsCampaign {

    public enum Status { PREVIEWED, SENT }

    private final UUID id;
    private final PlatformSmsTemplate template;
    private final String text;
    private final UUID createdBy;
    private final Instant createdAt;
    private final Instant expiresAt;
    private final int previewRecipients;
    private final BigDecimal estimatedCostUsd;
    private Status status;
    private String reason;
    private Instant sentAt;
    private int sentRecipients;

    @SuppressWarnings("java:S107")
    public PlatformSmsCampaign(UUID id, PlatformSmsTemplate template, String text, UUID createdBy, Instant createdAt,
                               Instant expiresAt, int previewRecipients, BigDecimal estimatedCostUsd, Status status,
                               String reason, Instant sentAt, int sentRecipients) {
        this.id = Objects.requireNonNull(id, "Campaign id is required");
        this.template = Objects.requireNonNull(template, "Template is required");
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Text is required");
        }
        this.text = text;
        this.createdBy = Objects.requireNonNull(createdBy, "Creator is required");
        this.createdAt = Objects.requireNonNull(createdAt, "Creation time is required");
        this.expiresAt = Objects.requireNonNull(expiresAt, "Expiry is required");
        this.previewRecipients = previewRecipients;
        this.estimatedCostUsd = Objects.requireNonNull(estimatedCostUsd, "Estimated cost is required");
        this.status = Objects.requireNonNull(status, "Status is required");
        this.reason = reason;
        this.sentAt = sentAt;
        this.sentRecipients = sentRecipients;
    }

    public static PlatformSmsCampaign preview(UUID id, PlatformSmsTemplate template, String text, UUID createdBy,
                                              Instant now, Instant expiresAt, int recipients,
                                              BigDecimal estimatedCostUsd) {
        return new PlatformSmsCampaign(id, template, text, createdBy, now, expiresAt, recipients, estimatedCostUsd,
                Status.PREVIEWED, null, null, 0);
    }

    /**
     * Marks the preview as sent to {@code recipients} members.
     *
     * @throws PlatformSmsStateException if it was already sent, expired or belongs to another member of the staff
     */
    public void send(UUID actorId, String reason, int recipients, Instant now) {
        requireSendableBy(actorId, now);
        if (recipients <= 0) {
            throw new PlatformSmsStateException("No member of a building has an alert phone with consent");
        }
        this.status = Status.SENT;
        this.reason = reason;
        this.sentAt = now;
        this.sentRecipients = recipients;
    }

    /**
     * @throws PlatformSmsStateException if it was already sent, expired or belongs to another member of the staff
     */
    public void requireSendableBy(UUID actorId, Instant now) {
        if (status == Status.SENT) {
            throw new PlatformSmsStateException("The SMS of preview " + id + " was already sent");
        }
        if (!createdBy.equals(actorId)) {
            throw new PlatformSmsStateException("Only the platform administrator who asked for the preview can send it");
        }
        if (!now.isBefore(expiresAt)) {
            throw new PlatformSmsStateException("The preview " + id + " expired; ask for a new one");
        }
    }

    public UUID getId() {
        return id;
    }

    public PlatformSmsTemplate getTemplate() {
        return template;
    }

    public String getText() {
        return text;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public int getPreviewRecipients() {
        return previewRecipients;
    }

    public BigDecimal getEstimatedCostUsd() {
        return estimatedCostUsd;
    }

    public Status getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public int getSentRecipients() {
        return sentRecipients;
    }
}
