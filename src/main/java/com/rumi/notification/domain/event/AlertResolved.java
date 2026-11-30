package com.rumi.notification.domain.event;

import com.rumi.notification.domain.model.Alert;

import java.time.Instant;
import java.util.UUID;

/**
 * An administrator resolved an alert (T10b). IAM writes it in the audit timeline of that user. Only ids and the time.
 *
 * @param userId who resolved it
 */
public record AlertResolved(UUID eventId, UUID alertId, UUID buildingId, UUID userId, Instant occurredAt) {

    public static final String EVENT_TYPE = "AlertResolved";

    public static AlertResolved of(Alert alert, UUID userId) {
        return new AlertResolved(UUID.randomUUID(), alert.getId(), alert.getBuildingId(), userId,
                alert.getResolvedAt());
    }
}
