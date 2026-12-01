package com.rumi.notification.infrastructure.messaging.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rumi.notification.domain.event.AlertAcknowledged;
import com.rumi.notification.domain.event.AlertResolved;
import com.rumi.notification.domain.event.PlatformSmsSent;
import com.rumi.notification.domain.event.NotificationEventOutbox;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Stores the events as JSON in outbox_events. MANDATORY: it refuses to run outside the transaction that changes the
 * alert, which is what makes the outbox atomic. The aggregate is the alert.
 */
@Component
public class JpaNotificationEventOutbox implements NotificationEventOutbox {

    private final SpringDataOutboxEventRepository repository;
    private final ObjectMapper objectMapper;

    public JpaNotificationEventOutbox(SpringDataOutboxEventRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(AlertAcknowledged event) {
        store(event.eventId(), event.alertId(), AlertAcknowledged.EVENT_TYPE, event, event.occurredAt());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(AlertResolved event) {
        store(event.eventId(), event.alertId(), AlertResolved.EVENT_TYPE, event, event.occurredAt());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(PlatformSmsSent event) {
        store(event.eventId(), event.campaignId(), PlatformSmsSent.EVENT_TYPE, event, event.occurredAt());
    }

    private void store(UUID eventId, UUID aggregateId, String eventType, Object event, Instant occurredAt) {
        repository.save(new OutboxEventJpaEntity(eventId, aggregateId, eventType, toJson(event), occurredAt));
    }

    private String toJson(Object event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize event " + event.getClass().getSimpleName(), exception);
        }
    }
}
