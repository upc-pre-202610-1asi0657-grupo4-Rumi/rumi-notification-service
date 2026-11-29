package com.rumi.notification.application;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * AlertContactChanged from IAM: the email of the user and all its buildings (a snapshot). Without buildings the
 * email is not needed and may be null. {@link #toString()} never prints the address.
 */
public record ApplyAlertContactCommand(UUID eventId, UUID userId, List<UUID> buildingIds, String email,
                                       Instant occurredAt) {

    public ApplyAlertContactCommand {
        Objects.requireNonNull(eventId, "Event id is required");
        Objects.requireNonNull(userId, "User id is required");
        buildingIds = List.copyOf(Objects.requireNonNull(buildingIds, "Building ids are required"));
        Objects.requireNonNull(occurredAt, "Occurrence time is required");
        if (!buildingIds.isEmpty() && (email == null || email.isBlank())) {
            throw new IllegalArgumentException("An email is required while the user belongs to a building");
        }
    }

    @Override
    public String toString() {
        return "ApplyAlertContactCommand[eventId=" + eventId + ", userId=" + userId + ", buildings="
                + buildingIds.size() + ", occurredAt=" + occurredAt + "]";
    }
}
