package com.rumi.notification.domain.repository;

import com.rumi.notification.domain.model.AlertRecipient;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Who gets the alert emails of each building, kept from the AlertContactChanged events of IAM.
 */
public interface AlertRecipientRepository {

    /**
     * When the contact of the user last changed (occurredAt of the last event applied), locking it until the
     * transaction ends so that two deliveries for the same user are applied one after the other. Empty if no event
     * was applied for the user yet.
     */
    Optional<Instant> lockLastContactChange(UUID userId);

    /**
     * Replaces every recipient of the user with {@code recipients} (empty deletes them all) and records the event
     * as the last one applied for the user.
     */
    void replaceForUser(UUID userId, List<AlertRecipient> recipients, UUID eventId, Instant occurredAt);

    List<AlertRecipient> findByBuildingId(UUID buildingId);

    Optional<AlertRecipient> find(UUID userId, UUID buildingId);

    /** Every member who gave an alert phone with consent, of any building (platform SMS, T10e). */
    List<AlertRecipient> findWithPhone();
}
