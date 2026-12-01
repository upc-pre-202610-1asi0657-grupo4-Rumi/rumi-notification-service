package com.rumi.notification.application;

import com.rumi.notification.domain.event.AlertAcknowledged;
import com.rumi.notification.domain.event.AlertResolved;
import com.rumi.notification.domain.event.NotificationEventOutbox;
import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertSeverity;
import com.rumi.notification.domain.model.AlertStatus;
import com.rumi.notification.domain.model.SensorThreshold;
import com.rumi.notification.domain.repository.AlertRepository;
import com.rumi.notification.domain.repository.SensorThresholdRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class AlertApplicationService {

    private final AlertRepository alertRepository;
    private final SensorThresholdRepository thresholdRepository;
    private final AlertDispatchPlanner dispatchPlanner;
    private final NotificationEventOutbox events;
    private final Clock clock;

    public AlertApplicationService(
            AlertRepository alertRepository,
            SensorThresholdRepository thresholdRepository,
            AlertDispatchPlanner dispatchPlanner,
            NotificationEventOutbox events,
            Clock clock
    ) {
        this.alertRepository = alertRepository;
        this.thresholdRepository = thresholdRepository;
        this.dispatchPlanner = dispatchPlanner;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Raises the alert of a risk index calculated by Seismic Correlation (US14, US16). The RabbitMQ
     * listener of the risk event calls this method. It is idempotent: when the same risk index arrives
     * again, for example because the broker redelivers the message, the alert already raised is
     * returned and no new alert is created. A new HIGH or CRITICAL alert also plans its emails, in the same
     * transaction (AlertDispatchPlanner).
     */
    @Transactional
    public Alert createAlertFromRisk(CreateAlertFromRiskCommand command) {
        AlertSeverity severity = AlertSeverity.fromRiskLevel(command.riskLevel());
        return alertRepository.findByRiskIndexId(command.riskIndexId())
                .orElseGet(() -> raise(Alert.fromSeismicRisk(
                        UUID.randomUUID(),
                        command.buildingId(),
                        command.riskIndexId(),
                        command.seismicEventId(),
                        severity,
                        command.calculatedAt(),
                        now()
                )));
    }

    /**
     * Compares a sensor reading with the threshold of its sensor (US15). Returns the alert raised, or
     * empty when the sensor has no threshold, the reading is below the warning value, or the sensor
     * already has an alert that is not resolved.
     */
    @Transactional
    public Optional<Alert> evaluateReading(EvaluateReadingCommand command) {
        Optional<SensorThreshold> threshold = thresholdRepository.findBySensorId(command.sensorId());
        if (threshold.isEmpty()) {
            return Optional.empty();
        }
        Optional<AlertSeverity> severity = threshold.get().classify(command.value());
        if (severity.isEmpty() || alertRepository.existsActiveThresholdAlert(command.sensorId())) {
            return Optional.empty();
        }
        Alert alert = Alert.fromThresholdExceeded(
                UUID.randomUUID(),
                threshold.get(),
                severity.get(),
                command.zone(),
                command.value(),
                command.recordedAt(),
                now()
        );
        return Optional.of(raise(alert));
    }

    private Alert raise(Alert alert) {
        Alert saved = alertRepository.save(alert);
        dispatchPlanner.plan(saved);
        return saved;
    }

    /**
     * Alerts of a building, newest first, optionally only those with one status.
     */
    public List<Alert> listAlerts(UUID buildingId, AlertStatus status) {
        if (buildingId == null) {
            throw new IllegalArgumentException("Building id is required");
        }
        return alertRepository.findByBuildingId(buildingId, status);
    }

    public Alert getAlert(UUID alertId) {
        return alertRepository.findById(alertId)
                .orElseThrow(() -> new AlertNotFoundException(alertId));
    }

    /**
     * Records that a user has seen an OPEN alert, and announces it (AlertAcknowledged, T10b) in the same transaction
     * for the audit timeline of the user.
     */
    @Transactional
    public Alert acknowledgeAlert(UUID alertId, UUID userId) {
        Alert alert = getAlert(alertId);
        alert.acknowledge(userId, now());
        Alert saved = alertRepository.save(alert);
        events.add(AlertAcknowledged.of(saved));
        return saved;
    }

    /**
     * Closes the alert on behalf of {@code userId}, and announces it (AlertResolved, T10b) in the same transaction.
     */
    @Transactional
    public Alert resolveAlert(UUID alertId, UUID userId) {
        Alert alert = getAlert(alertId);
        alert.resolve(now());
        Alert saved = alertRepository.save(alert);
        events.add(AlertResolved.of(saved, userId));
        return saved;
    }

    /**
     * Creates the threshold of a sensor or changes its limits (US15). A sensor keeps the building it was
     * first configured with.
     */
    @Transactional
    public SensorThreshold configureThreshold(UUID sensorId, UUID buildingId, double warningValue,
                                              double criticalValue) {
        Optional<SensorThreshold> existing = thresholdRepository.findBySensorId(sensorId);
        if (existing.isEmpty()) {
            return thresholdRepository.save(
                    new SensorThreshold(sensorId, buildingId, warningValue, criticalValue, now()));
        }
        SensorThreshold threshold = existing.get();
        if (!threshold.belongsTo(buildingId)) {
            // The sensor has a threshold in another building: "not found" for this one, without naming the other.
            throw new ThresholdNotFoundException(sensorId);
        }
        threshold.changeLimits(warningValue, criticalValue, now());
        return thresholdRepository.save(threshold);
    }

    public SensorThreshold getThreshold(UUID sensorId) {
        return thresholdRepository.findBySensorId(sensorId)
                .orElseThrow(() -> new ThresholdNotFoundException(sensorId));
    }

    public List<SensorThreshold> listThresholds(UUID buildingId) {
        if (buildingId == null) {
            throw new IllegalArgumentException("Building id is required");
        }
        return thresholdRepository.findByBuildingId(buildingId);
    }

    private Instant now() {
        return Timestamps.now(clock);
    }
}
