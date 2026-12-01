package com.rumi.notification.application;

import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.repository.AlertRecipientRepository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

final class InMemoryAlertRecipientRepository implements AlertRecipientRepository {

    final List<AlertRecipient> recipients = new ArrayList<>();
    final Map<UUID, Instant> lastChanges = new HashMap<>();

    @Override
    public Optional<Instant> lockLastContactChange(UUID userId) {
        return Optional.ofNullable(lastChanges.get(userId));
    }

    @Override
    public void replaceForUser(UUID userId, List<AlertRecipient> current, UUID eventId, Instant occurredAt) {
        recipients.removeIf(recipient -> recipient.userId().equals(userId));
        recipients.addAll(current);
        lastChanges.put(userId, occurredAt);
    }

    @Override
    public List<AlertRecipient> findByBuildingId(UUID buildingId) {
        return recipients.stream()
                .filter(recipient -> recipient.buildingId().equals(buildingId))
                .sorted(Comparator.comparing(AlertRecipient::userId))
                .toList();
    }

    @Override
    public Optional<AlertRecipient> find(UUID userId, UUID buildingId) {
        return recipients.stream()
                .filter(recipient -> recipient.userId().equals(userId) && recipient.buildingId().equals(buildingId))
                .findFirst();
    }

    @Override
    public List<AlertRecipient> findWithPhone() {
        return recipients.stream()
                .filter(AlertRecipient::hasPhone)
                .sorted(Comparator.comparing(AlertRecipient::userId))
                .toList();
    }
}
