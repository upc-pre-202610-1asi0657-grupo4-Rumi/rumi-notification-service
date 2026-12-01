package com.rumi.notification.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * The last AlertContactChanged applied for a user, so that a redelivered or older event is discarded even after
 * every recipient row of the user was deleted. It holds no personal data beyond the user id.
 */
@Entity
@Table(name = "alert_contact_versions")
public class AlertContactVersionJpaEntity {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "last_event_id", nullable = false)
    private UUID lastEventId;

    @Column(name = "last_occurred_at", nullable = false)
    private Instant lastOccurredAt;

    protected AlertContactVersionJpaEntity() {
    }

    public AlertContactVersionJpaEntity(UUID userId, UUID lastEventId, Instant lastOccurredAt) {
        this.userId = userId;
        this.lastEventId = lastEventId;
        this.lastOccurredAt = lastOccurredAt;
    }

    void changeTo(UUID eventId, Instant occurredAt) {
        this.lastEventId = eventId;
        this.lastOccurredAt = occurredAt;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getLastEventId() {
        return lastEventId;
    }

    public Instant getLastOccurredAt() {
        return lastOccurredAt;
    }
}
