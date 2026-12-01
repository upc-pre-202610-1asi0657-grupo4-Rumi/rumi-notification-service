package com.rumi.notification.domain.model;

import com.rumi.notification.domain.service.PushMessage;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A device of a user that gets the push alerts of its buildings, kept from the AlertContactChanged events of IAM.
 * The Firebase token is used only to push alerts (Ley 29733); {@link #toString()} shows only its last characters.
 * {@code updatedAt} is the time IAM last registered the device: it decides who owns a token that moved between
 * users.
 */
public record AlertDevice(UUID id, UUID userId, String token, DevicePlatform platform, Instant updatedAt) {

    public static final int MAX_TOKEN_LENGTH = 1024;

    public AlertDevice {
        Objects.requireNonNull(id, "Device id is required");
        Objects.requireNonNull(userId, "User id is required");
        if (token == null || token.isBlank() || token.length() > MAX_TOKEN_LENGTH) {
            throw new IllegalArgumentException("Device token is not valid");
        }
        Objects.requireNonNull(platform, "Device platform is required");
        Objects.requireNonNull(updatedAt, "Device update time is required");
    }

    @Override
    public String toString() {
        return "AlertDevice[id=" + id + ", userId=" + userId + ", token=" + PushMessage.mask(token)
                + ", platform=" + platform + "]";
    }
}
