package com.rumi.notification.application;

import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.repository.AlertDeviceRepository;
import com.rumi.notification.domain.repository.AlertRecipientRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Keeps the alert recipients of each building, and the devices of each user, from the AlertContactChanged events of
 * IAM. Each event is a snapshot of the user, so it replaces what is held for the user: a building or a device that
 * is no longer listed is deleted, and so is everything of a user without buildings (Ley 29733: nothing is kept that
 * is not needed for the alerts).
 * <p>
 * Idempotent and ordered by {@code occurredAt}: an event that is not newer than the last one applied for the user
 * (the same event delivered again, or an older one that arrives late after a retry) is discarded.
 */
@Service
public class AlertContactApplicationService {

    private final AlertRecipientRepository recipients;
    private final AlertDeviceRepository devices;

    public AlertContactApplicationService(AlertRecipientRepository recipients, AlertDeviceRepository devices) {
        this.recipients = recipients;
        this.devices = devices;
    }

    /**
     * @return false if the event was discarded because a newer or equal one was already applied
     * @throws IllegalArgumentException if the email or a device is not valid
     */
    @Transactional
    public boolean apply(ApplyAlertContactCommand command) {
        Optional<Instant> lastChange = recipients.lockLastContactChange(command.userId());
        if (lastChange.isPresent() && !command.occurredAt().isAfter(lastChange.get())) {
            return false;
        }
        List<AlertRecipient> current = command.buildingIds().stream()
                .distinct()
                .map(buildingId -> new AlertRecipient(command.userId(), buildingId, command.email(),
                        command.phone()))
                .toList();
        recipients.replaceForUser(command.userId(), current, command.eventId(), command.occurredAt());
        if (command.buildingIds().isEmpty()) {
            devices.replaceForUser(command.userId(), List.of());
        } else if (command.devices() != null) {
            devices.replaceForUser(command.userId(), command.devices().stream()
                    .map(device -> new AlertDeviceRepository.IncomingDevice(
                            device.token(), device.platform(), device.updatedAt()))
                    .toList());
        }
        return true;
    }
}
