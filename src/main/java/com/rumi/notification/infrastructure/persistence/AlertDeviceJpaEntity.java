package com.rumi.notification.infrastructure.persistence;

import com.rumi.notification.domain.model.DevicePlatform;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * One row of alert_devices: the user, the Firebase token, the platform and when IAM last registered it.
 */
@Entity
@Table(name = "alert_devices")
public class AlertDeviceJpaEntity {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "token", nullable = false, unique = true, length = 1024)
    private String token;

    @Enumerated(EnumType.STRING)
    @Column(name = "platform", nullable = false, length = 10)
    private DevicePlatform platform;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AlertDeviceJpaEntity() {
    }

    public AlertDeviceJpaEntity(UUID id, UUID userId, String token, DevicePlatform platform, Instant updatedAt) {
        this.id = id;
        this.userId = userId;
        this.token = token;
        this.platform = platform;
        this.updatedAt = updatedAt;
    }

    void assignTo(UUID userId, DevicePlatform platform, Instant updatedAt) {
        this.userId = userId;
        this.platform = platform;
        this.updatedAt = updatedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getToken() {
        return token;
    }

    public DevicePlatform getPlatform() {
        return platform;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
