package com.rumi.notification.infrastructure.persistence;

import com.rumi.notification.domain.model.DispatchChannel;
import com.rumi.notification.domain.model.DispatchStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/**
 * One row of alert_dispatches. It holds no address and no body. Persistable: a new dispatch is inserted without a
 * select first, and an update of a locked one is a plain update.
 */
@Entity
@Table(name = "alert_dispatches")
public class AlertDispatchJpaEntity implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "alert_id", nullable = false)
    private UUID alertId;

    @Column(name = "building_id", nullable = false)
    private UUID buildingId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 10)
    private DispatchChannel channel;

    @Column(name = "device_id")
    private UUID deviceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private DispatchStatus status;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "provider_message_id", length = 200)
    private String providerMessageId;

    @Column(name = "last_error", length = 200)
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @jakarta.persistence.Transient
    private boolean isNew;

    protected AlertDispatchJpaEntity() {
    }

    @SuppressWarnings("java:S107")
    AlertDispatchJpaEntity(UUID id, UUID alertId, UUID buildingId, UUID userId, DispatchChannel channel,
                           UUID deviceId, DispatchStatus status, int attempts, Instant nextAttemptAt,
                           String providerMessageId, String lastError, Instant createdAt, Instant sentAt,
                           boolean isNew) {
        this.id = id;
        this.alertId = alertId;
        this.buildingId = buildingId;
        this.userId = userId;
        this.channel = channel;
        this.deviceId = deviceId;
        this.status = status;
        this.attempts = attempts;
        this.nextAttemptAt = nextAttemptAt;
        this.providerMessageId = providerMessageId;
        this.lastError = lastError;
        this.createdAt = createdAt;
        this.sentAt = sentAt;
        this.isNew = isNew;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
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
