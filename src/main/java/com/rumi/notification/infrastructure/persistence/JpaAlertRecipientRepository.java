package com.rumi.notification.infrastructure.persistence;

import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.repository.AlertRecipientRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JpaAlertRecipientRepository implements AlertRecipientRepository {

    private final SpringDataAlertRecipientRepository recipients;
    private final SpringDataAlertContactVersionRepository versions;

    public JpaAlertRecipientRepository(SpringDataAlertRecipientRepository recipients,
                                       SpringDataAlertContactVersionRepository versions) {
        this.recipients = recipients;
        this.versions = versions;
    }

    @Override
    public Optional<Instant> lockLastContactChange(UUID userId) {
        return versions.lockByUserId(userId).map(AlertContactVersionJpaEntity::getLastOccurredAt);
    }

    @Override
    public void replaceForUser(UUID userId, List<AlertRecipient> current, UUID eventId, Instant occurredAt) {
        recipients.deleteByUserId(userId);
        recipients.saveAll(current.stream()
                .map(recipient -> new AlertRecipientJpaEntity(
                        recipient.userId(), recipient.buildingId(), recipient.email(), recipient.phone()))
                .toList());
        AlertContactVersionJpaEntity version = versions.findById(userId)
                .orElseGet(() -> new AlertContactVersionJpaEntity(userId, eventId, occurredAt));
        version.changeTo(eventId, occurredAt);
        versions.save(version);
    }

    @Override
    public List<AlertRecipient> findByBuildingId(UUID buildingId) {
        return recipients.findByBuildingIdOrderByUserIdAsc(buildingId).stream().map(this::toDomain).toList();
    }

    @Override
    public Optional<AlertRecipient> find(UUID userId, UUID buildingId) {
        return recipients.findById(new AlertRecipientJpaEntity.Key(userId, buildingId)).map(this::toDomain);
    }

    @Override
    public List<AlertRecipient> findWithPhone() {
        return recipients.findByPhoneIsNotNullOrderByUserIdAscBuildingIdAsc().stream().map(this::toDomain).toList();
    }

    private AlertRecipient toDomain(AlertRecipientJpaEntity entity) {
        return new AlertRecipient(entity.getUserId(), entity.getBuildingId(), entity.getEmail(), entity.getPhone());
    }
}
