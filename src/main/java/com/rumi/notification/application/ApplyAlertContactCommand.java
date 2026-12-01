package com.rumi.notification.application;

import com.rumi.notification.domain.model.DevicePlatform;
import com.rumi.notification.domain.service.PushMessage;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * AlertContactChanged from IAM: the email, the alert phone, the devices and all the buildings of the user (a
 * snapshot). Without buildings the email is not needed and may be null. {@code phone} is null when the user has not
 * consented to the SMS (or the publisher is older than the SMS alerts): the recipient then gets no SMS.
 * {@code devices} is null when the event comes from a publisher older than T7: the devices held for the user are then
 * left as they are. {@link #toString()} never prints the address, the phone nor the tokens.
 */
public record ApplyAlertContactCommand(UUID eventId, UUID userId, List<UUID> buildingIds, String email, String phone,
                                       List<Device> devices, Instant occurredAt) {

    /** A device of the user; {@code updatedAt} decides who owns a token that moved between users. */
    public record Device(String token, DevicePlatform platform, Instant updatedAt) {

        public Device {
            if (token == null || token.isBlank()) {
                throw new IllegalArgumentException("Device token is required");
            }
            Objects.requireNonNull(platform, "Device platform is required");
            Objects.requireNonNull(updatedAt, "Device update time is required");
        }

        @Override
        public String toString() {
            return "Device[token=" + PushMessage.mask(token) + ", platform=" + platform + "]";
        }
    }

    public ApplyAlertContactCommand {
        Objects.requireNonNull(eventId, "Event id is required");
        Objects.requireNonNull(userId, "User id is required");
        buildingIds = List.copyOf(Objects.requireNonNull(buildingIds, "Building ids are required"));
        devices = devices == null ? null : List.copyOf(devices);
        Objects.requireNonNull(occurredAt, "Occurrence time is required");
        if (!buildingIds.isEmpty() && (email == null || email.isBlank())) {
            throw new IllegalArgumentException("An email is required while the user belongs to a building");
        }
    }

    @Override
    public String toString() {
        return "ApplyAlertContactCommand[eventId=" + eventId + ", userId=" + userId + ", buildings="
                + buildingIds.size() + ", phone=" + (phone != null) + ", devices=" + (devices == null ? "unchanged" : devices.size())
                + ", occurredAt=" + occurredAt + "]";
    }
}
