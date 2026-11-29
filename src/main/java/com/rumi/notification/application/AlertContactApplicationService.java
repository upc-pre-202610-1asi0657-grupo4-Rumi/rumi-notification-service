package com.rumi.notification.application;

import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.repository.AlertRecipientRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Keeps the alert recipients of each building from the AlertContactChanged events of IAM. Each event is a snapshot
 * of the user, so it replaces what is held for the user: a building that is no longer listed is deleted, and so is
 * every row of a user without buildings (Ley 29733: nothing is kept that is not needed for the alerts).
 * <p>
 * Idempotent and ordered by {@code occurredAt}: an event that is not newer than the last one applied for the user
 * (the same event delivered again, or an older one that arrives late after a retry) is discarded.
 */
@Service
public class AlertContactApplicationService {

    private final AlertRecipientRepository recipients;

    public AlertContactApplicationService(AlertRecipientRepository recipients) {
        this.recipients = recipients;
    }

    /**
     * @return false if the event was discarded because a newer or equal one was already applied
     * @throws IllegalArgumentException if the email is not a valid address
     */
    @Transactional
    public boolean apply(ApplyAlertContactCommand command) {
        Optional<Instant> lastChange = recipients.lockLastContactChange(command.userId());
        if (lastChange.isPresent() && !command.occurredAt().isAfter(lastChange.get())) {
            return false;
        }
        List<AlertRecipient> current = command.buildingIds().stream()
                .distinct()
                .map(buildingId -> new AlertRecipient(command.userId(), buildingId, command.email()))
                .toList();
        recipients.replaceForUser(command.userId(), current, command.eventId(), command.occurredAt());
        return true;
    }
}
