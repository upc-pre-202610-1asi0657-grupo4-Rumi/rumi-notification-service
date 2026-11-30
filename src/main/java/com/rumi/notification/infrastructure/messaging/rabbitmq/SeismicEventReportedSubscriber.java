package com.rumi.notification.infrastructure.messaging.rabbitmq;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rumi.notification.application.LatestEarthquakeApplicationService;
import com.rumi.notification.domain.model.ReportedEarthquake;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

/**
 * Keeps the latest earthquake reported by the IGP from SeismicEventReported (T10b). The body is read here, not by the
 * message converter, so the contract is only the JSON (unknown fields are ignored). A malformed or incomplete message
 * goes to the dead letter queue.
 */
@Component
public class SeismicEventReportedSubscriber {

    private static final Logger LOGGER = LoggerFactory.getLogger(SeismicEventReportedSubscriber.class);

    private final LatestEarthquakeApplicationService latestEarthquake;
    private final ObjectMapper objectMapper;

    public SeismicEventReportedSubscriber(LatestEarthquakeApplicationService latestEarthquake,
                                          ObjectMapper objectMapper) {
        this.latestEarthquake = latestEarthquake;
        this.objectMapper = objectMapper.copy().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    @RabbitListener(queues = NotificationEventsConfiguration.SEISMIC_EVENT_REPORTED_QUEUE,
            containerFactory = NotificationEventsConfiguration.CONTAINER_FACTORY)
    public void onSeismicEventReported(Message message) {
        SeismicEventReportedMessage event = read(message);
        boolean replaced = latestEarthquake.apply(new ReportedEarthquake(event.igpCode(), event.magnitude(),
                event.reference(), event.latitude(), event.longitude(), event.depthKm(), event.occurredAt(),
                event.reportedAt()));
        LOGGER.info("SeismicEventReported {} for IGP report {}: {}", event.eventId(), event.igpCode(),
                replaced ? "stored as the latest earthquake" : "not newer than the stored one");
    }

    private SeismicEventReportedMessage read(Message message) {
        try {
            SeismicEventReportedMessage event = objectMapper.readValue(message.getBody(),
                    SeismicEventReportedMessage.class);
            if (event == null || !event.isComplete()) {
                throw new AmqpRejectAndDontRequeueException("SeismicEventReported message is missing fields");
            }
            return event;
        } catch (IOException malformed) {
            throw new AmqpRejectAndDontRequeueException("SeismicEventReported message is not valid JSON", malformed);
        }
    }

    /** JSON of rumi-seismic-service on rumi.seismic-correlation.events, routing key seismic-correlation.event.reported. */
    record SeismicEventReportedMessage(UUID eventId, String igpCode, Double magnitude, String reference,
                                       Double latitude, Double longitude, Double depthKm, Instant occurredAt,
                                       Instant reportedAt) {

        boolean isComplete() {
            return eventId != null && igpCode != null && !igpCode.isBlank() && magnitude != null && reference != null
                    && latitude != null && longitude != null && occurredAt != null && reportedAt != null;
        }
    }
}
