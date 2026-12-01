package com.rumi.notification.infrastructure.messaging.rabbitmq;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * JSON published by rumi-iam-service on rumi.iam.events with routing key iam.alert-contact.changed. Unknown fields
 * are ignored, so the publisher can add fields. {@code devices} is absent in events published before T7 (null);
 * {@code phone} is absent before the SMS alerts and null when the user has not consented to them.
 * {@link #toString()} never prints the address nor the tokens.
 */
public record AlertContactChangedMessage(UUID eventId, UUID userId, List<UUID> buildingIds, String email,
                                         String phone, List<Device> devices, Instant occurredAt) {

    /** A device of the user: Firebase token, platform (ANDROID, IOS or WEB) and when IAM last registered it. */
    public record Device(String token, String platform, Instant updatedAt) {

        boolean isComplete() {
            return token != null && !token.isBlank() && platform != null && updatedAt != null;
        }

        @Override
        public String toString() {
            return "Device[platform=" + platform + "]";
        }
    }

    boolean isComplete() {
        return eventId != null && userId != null && buildingIds != null && occurredAt != null
                && !buildingIds.contains(null) && (buildingIds.isEmpty() || (email != null && !email.isBlank()))
                && (devices == null || devices.stream().allMatch(device -> device != null && device.isComplete()));
    }

    @Override
    public String toString() {
        return "AlertContactChangedMessage[eventId=" + eventId + ", userId=" + userId + "]";
    }
}
