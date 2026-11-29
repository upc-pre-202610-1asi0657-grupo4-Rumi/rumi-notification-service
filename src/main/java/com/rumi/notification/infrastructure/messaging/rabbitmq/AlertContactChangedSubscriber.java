package com.rumi.notification.infrastructure.messaging.rabbitmq;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rumi.notification.application.AlertContactApplicationService;
import com.rumi.notification.application.ApplyAlertContactCommand;
import com.rumi.notification.domain.model.DevicePlatform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

/**
 * Keeps the alert recipients from the AlertContactChanged events of IAM. The body is read here, not by a message
 * converter, so the contract is only the JSON (no Java type headers). A malformed message goes to the dead letter
 * queue, where it lives at most 7 days because it may carry an email and device tokens; the same event delivered
 * twice, or an older one, is discarded. The logs show the user and the event, never the address nor a token.
 */
@Component
public class AlertContactChangedSubscriber {

    private static final Logger LOGGER = LoggerFactory.getLogger(AlertContactChangedSubscriber.class);

    private final AlertContactApplicationService contactService;
    private final ObjectMapper objectMapper;

    public AlertContactChangedSubscriber(AlertContactApplicationService contactService, ObjectMapper objectMapper) {
        this.contactService = contactService;
        this.objectMapper = objectMapper.copy().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    @RabbitListener(queues = AlertContactMessagingConfiguration.ALERT_CONTACT_CHANGED_QUEUE,
            containerFactory = AlertContactMessagingConfiguration.CONTAINER_FACTORY)
    public void onAlertContactChanged(Message message) {
        AlertContactChangedMessage event = read(message);
        try {
            boolean applied = contactService.apply(new ApplyAlertContactCommand(event.eventId(), event.userId(),
                    event.buildingIds(), event.email(), event.phone(), devices(event), event.occurredAt()));
            if (applied) {
                LOGGER.info("Alert contact of user {} now covers {} building(s) (event {})",
                        event.userId(), event.buildingIds().size(), event.eventId());
            } else {
                LOGGER.info("AlertContactChanged {} is not newer than the last one applied for user {}; discarded",
                        event.eventId(), event.userId());
            }
        } catch (IllegalArgumentException invalid) {
            throw new AmqpRejectAndDontRequeueException(
                    "AlertContactChanged " + event.eventId() + " rejected: invalid contact");
        } catch (DataIntegrityViolationException concurrentFirstEvent) {
            // Two first events of the same user were applied at once; the retry sees the one that committed.
            throw new IllegalStateException("AlertContactChanged " + event.eventId()
                    + " conflicted with a concurrent event of user " + event.userId() + "; retrying");
        }
    }

    private static List<ApplyAlertContactCommand.Device> devices(AlertContactChangedMessage event) {
        if (event.devices() == null) {
            return null;
        }
        return event.devices().stream()
                .map(device -> new ApplyAlertContactCommand.Device(device.token(),
                        DevicePlatform.valueOf(device.platform().trim().toUpperCase(Locale.ROOT)),
                        device.updatedAt()))
                .toList();
    }

    private AlertContactChangedMessage read(Message message) {
        try {
            AlertContactChangedMessage event =
                    objectMapper.readValue(message.getBody(), AlertContactChangedMessage.class);
            if (event == null || !event.isComplete()) {
                throw new AmqpRejectAndDontRequeueException("AlertContactChanged message is missing fields");
            }
            return event;
        } catch (IOException malformed) {
            // The parser message is left out: it could quote the body, which may carry an email.
            throw new AmqpRejectAndDontRequeueException("AlertContactChanged message is not valid JSON");
        }
    }
}
