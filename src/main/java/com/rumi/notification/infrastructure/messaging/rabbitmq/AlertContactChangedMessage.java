package com.rumi.notification.infrastructure.messaging.rabbitmq;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * JSON published by rumi-iam-service on rumi.iam.events with routing key iam.alert-contact.changed. Unknown fields
 * are ignored, so the publisher can add fields. {@link #toString()} never prints the address.
 */
public record AlertContactChangedMessage(UUID eventId, UUID userId, List<UUID> buildingIds, String email,
                                         Instant occurredAt) {

    boolean isComplete() {
        return eventId != null && userId != null && buildingIds != null && occurredAt != null
                && !buildingIds.contains(null) && (buildingIds.isEmpty() || (email != null && !email.isBlank()));
    }

    @Override
    public String toString() {
        return "AlertContactChangedMessage[eventId=" + eventId + ", userId=" + userId + "]";
    }
}
