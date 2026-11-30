package com.rumi.notification.domain.event;

import com.rumi.notification.domain.model.Alert;

import java.time.Instant;
import java.util.UUID;

/**
 * An administrator acknowledged an alert (T10b). IAM writes it in the audit timeline of that user. Only ids and the
 * time: no text of the alert.
 *
 * @param userId who acknowledged it
 */
public record AlertAcknowledged(UUID eventId, UUID alertId, UUID buildingId, UUID userId, Instant occurredAt) {

    public static final String EVENT_TYPE = "AlertAcknowledged";

    public static AlertAcknowledged of(Alert alert) {
        return new AlertAcknowledged(UUID.randomUUID(), alert.getId(), alert.getBuildingId(),
                alert.getAcknowledgedBy(), alert.getAcknowledgedAt());
    }
}
