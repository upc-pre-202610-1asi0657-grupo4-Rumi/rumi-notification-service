package com.rumi.notification.application;

import com.rumi.notification.domain.event.AlertAcknowledged;
import com.rumi.notification.domain.event.AlertResolved;
import com.rumi.notification.AlertFixtures;
import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertDevice;
import com.rumi.notification.domain.model.AlertDispatch;
import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.model.AlertSeverity;
import com.rumi.notification.domain.model.AlertStateException;
import com.rumi.notification.domain.model.AlertStatus;
import com.rumi.notification.domain.model.AlertType;
import com.rumi.notification.domain.model.DevicePlatform;
import com.rumi.notification.domain.model.DispatchChannel;
import com.rumi.notification.domain.repository.AlertDeviceRepository;
import com.rumi.notification.domain.model.DispatchStatus;
import com.rumi.notification.domain.model.SensorThreshold;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class AlertApplicationServiceTest {

    private static final UUID BUILDING_ID = AlertFixtures.BUILDING_ID;
    private static final UUID SENSOR_ID = AlertFixtures.SENSOR_ID;

    private final InMemoryAlertRepository alertRepository = new InMemoryAlertRepository();
    private final InMemorySensorThresholdRepository thresholdRepository = new InMemorySensorThresholdRepository();
    private final InMemoryAlertRecipientRepository recipients = new InMemoryAlertRecipientRepository();
    private final InMemoryAlertDispatchRepository dispatches = new InMemoryAlertDispatchRepository();
    private final InMemoryAlertDeviceRepository devices = new InMemoryAlertDeviceRepository();
    private final Clock clock = Clock.fixed(AlertFixtures.NOW, ZoneOffset.UTC);
    private final RecordingNotificationEventOutbox outbox = new RecordingNotificationEventOutbox();
    private final AlertApplicationService service = new AlertApplicationService(alertRepository, thresholdRepository,
            new AlertDispatchPlanner(recipients, devices, dispatches, AlertChannelPolicies.DEFAULT,
                    AlertChannelPolicies.PUSH, AlertChannelPolicies.SMS, AlertChannelPolicies.SMS_CAPS, clock), outbox,
            clock);

    private CreateAlertFromRiskCommand risk(UUID riskIndexId, String level) {
        return new CreateAlertFromRiskCommand(BUILDING_ID, riskIndexId, UUID.randomUUID(), level,
                AlertFixtures.CALCULATED_AT);
    }

    private EvaluateReadingCommand reading(double value) {
        return new EvaluateReadingCommand(SENSOR_ID, BUILDING_ID, "FLOOR-3-NORTH", value, AlertFixtures.CALCULATED_AT);
    }

    @Test
    void theStoredInstantsHaveNoFractionOfASecond() {
        Clock withNanoseconds = Clock.fixed(AlertFixtures.NOW.plusNanos(122_094_500), ZoneOffset.UTC);
        AlertApplicationService serviceWithNanoseconds = new AlertApplicationService(alertRepository,
                thresholdRepository, new AlertDispatchPlanner(recipients, devices, dispatches,
                AlertChannelPolicies.DEFAULT, AlertChannelPolicies.PUSH, AlertChannelPolicies.SMS,
                AlertChannelPolicies.SMS_CAPS, withNanoseconds), outbox, withNanoseconds);

        Alert alert = serviceWithNanoseconds.createAlertFromRisk(risk(UUID.randomUUID(), "HIGH"));

        assertThat(alert.getCreatedAt()).isEqualTo(AlertFixtures.NOW);
    }

    @Test
    void createsAnOpenAlertFromARiskIndex() {
        UUID riskIndexId = UUID.randomUUID();

        Alert alert = service.createAlertFromRisk(risk(riskIndexId, "HIGH"));

        assertThat(alert.getBuildingId()).isEqualTo(BUILDING_ID);
        assertThat(alert.getRiskIndexId()).isEqualTo(riskIndexId);
        assertThat(alert.getSeverity()).isEqualTo(AlertSeverity.HIGH);
        assertThat(alert.getStatus()).isEqualTo(AlertStatus.OPEN);
        assertThat(alert.getCreatedAt()).isEqualTo(AlertFixtures.NOW);
        assertThat(alertRepository.saved()).containsExactly(alert);
    }

    @Test
    void aCriticalRiskIndexRaisesAnEvacuationAlert() {
        Alert alert = service.createAlertFromRisk(risk(UUID.randomUUID(), "CRITICAL"));

        assertThat(alert.isEvacuationRequired()).isTrue();
    }

    @Test
    void theSameRiskIndexReceivedTwiceRaisesOnlyOneAlert() {
        UUID riskIndexId = UUID.randomUUID();

        Alert first = service.createAlertFromRisk(risk(riskIndexId, "MEDIUM"));
        Alert second = service.createAlertFromRisk(risk(riskIndexId, "MEDIUM"));

        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(alertRepository.saved()).hasSize(1);
    }

    @Test
    void aCriticalAlertPlansOneEmailPerMemberOfTheBuilding() {
        UUID resident = UUID.randomUUID();
        UUID administrator = UUID.randomUUID();
        recipients.replaceForUser(resident, List.of(new AlertRecipient(resident, BUILDING_ID, "luis@rumi.pe")),
                UUID.randomUUID(), AlertFixtures.NOW);
        recipients.replaceForUser(administrator,
                List.of(new AlertRecipient(administrator, BUILDING_ID, "ana@rumi.pe")),
                UUID.randomUUID(), AlertFixtures.NOW);
        UUID otherBuildingUser = UUID.randomUUID();
        recipients.replaceForUser(otherBuildingUser,
                List.of(new AlertRecipient(otherBuildingUser, UUID.randomUUID(), "otro@rumi.pe")),
                UUID.randomUUID(), AlertFixtures.NOW);

        Alert alert = service.createAlertFromRisk(risk(UUID.randomUUID(), "CRITICAL"));

        assertThat(dispatches.findByAlertId(alert.getId()))
                .extracting(AlertDispatch::getUserId, AlertDispatch::getChannel, AlertDispatch::getStatus)
                .containsExactlyInAnyOrder(
                        tuple(resident, DispatchChannel.EMAIL, DispatchStatus.PENDING),
                        tuple(administrator, DispatchChannel.EMAIL, DispatchStatus.PENDING));
    }

    @Test
    void aCriticalAlertPlansOnePushPerDeviceOfEachMemberAndOneEmailPerMember() {
        UUID resident = UUID.randomUUID();
        recipients.replaceForUser(resident, List.of(new AlertRecipient(resident, BUILDING_ID, "luis@rumi.pe")),
                UUID.randomUUID(), AlertFixtures.NOW);
        devices.replaceForUser(resident, List.of(
                new AlertDeviceRepository.IncomingDevice("token-phone", DevicePlatform.ANDROID, AlertFixtures.NOW),
                new AlertDeviceRepository.IncomingDevice("token-browser", DevicePlatform.WEB, AlertFixtures.NOW)));

        Alert alert = service.createAlertFromRisk(risk(UUID.randomUUID(), "CRITICAL"));

        List<AlertDispatch> planned = dispatches.findByAlertId(alert.getId());
        assertThat(planned).extracting(AlertDispatch::getChannel)
                .containsExactlyInAnyOrder(DispatchChannel.PUSH, DispatchChannel.PUSH, DispatchChannel.EMAIL);
        assertThat(planned).filteredOn(dispatch -> dispatch.getChannel() == DispatchChannel.PUSH)
                .extracting(AlertDispatch::getDeviceId)
                .containsExactlyInAnyOrderElementsOf(devices.findByUserId(resident).stream()
                        .map(AlertDevice::id).toList());
    }

    @Test
    void aMediumAlertIsNeitherPushedNorEmailed() {
        UUID resident = UUID.randomUUID();
        recipients.replaceForUser(resident, List.of(new AlertRecipient(resident, BUILDING_ID, "luis@rumi.pe")),
                UUID.randomUUID(), AlertFixtures.NOW);
        devices.replaceForUser(resident, List.of(
                new AlertDeviceRepository.IncomingDevice("token-phone", DevicePlatform.ANDROID, AlertFixtures.NOW)));

        Alert alert = service.createAlertFromRisk(risk(UUID.randomUUID(), "MEDIUM"));

        assertThat(dispatches.findByAlertId(alert.getId())).isEmpty();
    }

    @Test
    void highAlertsAreEmailedButMediumAndLowAreNot() {
        UUID resident = UUID.randomUUID();
        recipients.replaceForUser(resident, List.of(new AlertRecipient(resident, BUILDING_ID, "luis@rumi.pe")),
                UUID.randomUUID(), AlertFixtures.NOW);

        Alert high = service.createAlertFromRisk(risk(UUID.randomUUID(), "HIGH"));
        Alert medium = service.createAlertFromRisk(risk(UUID.randomUUID(), "MEDIUM"));
        Alert low = service.createAlertFromRisk(risk(UUID.randomUUID(), "LOW"));

        assertThat(dispatches.findByAlertId(high.getId())).hasSize(1);
        assertThat(dispatches.findByAlertId(medium.getId())).isEmpty();
        assertThat(dispatches.findByAlertId(low.getId())).isEmpty();
    }

    @Test
    void theSameRiskIndexReceivedTwicePlansTheEmailsOnce() {
        UUID resident = UUID.randomUUID();
        recipients.replaceForUser(resident, List.of(new AlertRecipient(resident, BUILDING_ID, "luis@rumi.pe")),
                UUID.randomUUID(), AlertFixtures.NOW);
        UUID riskIndexId = UUID.randomUUID();

        service.createAlertFromRisk(risk(riskIndexId, "CRITICAL"));
        service.createAlertFromRisk(risk(riskIndexId, "CRITICAL"));

        assertThat(dispatches.dispatches).hasSize(1);
    }

    @Test
    void aThresholdAlertIsEmailedToo() {
        UUID resident = UUID.randomUUID();
        recipients.replaceForUser(resident, List.of(new AlertRecipient(resident, BUILDING_ID, "luis@rumi.pe")),
                UUID.randomUUID(), AlertFixtures.NOW);
        service.configureThreshold(SENSOR_ID, BUILDING_ID, 0.05, 0.10);

        Alert alert = service.evaluateReading(reading(0.07)).orElseThrow();

        assertThat(alert.getSeverity()).isEqualTo(AlertSeverity.HIGH);
        assertThat(dispatches.findByAlertId(alert.getId())).hasSize(1);
    }

    @Test
    void rejectsAnUnknownRiskLevelWithoutSavingAnAlert() {
        assertThatThrownBy(() -> service.createAlertFromRisk(risk(UUID.randomUUID(), "SEVERE")))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(alertRepository.saved()).isEmpty();
    }

    @Test
    void theRiskCommandRequiresEveryField() {
        assertThatThrownBy(() -> new CreateAlertFromRiskCommand(null, UUID.randomUUID(), UUID.randomUUID(),
                "LOW", AlertFixtures.CALCULATED_AT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Building id is required");
    }

    @Test
    void aReadingAboveTheCriticalValueRaisesACriticalThresholdAlert() {
        service.configureThreshold(SENSOR_ID, BUILDING_ID, 0.05, 0.10);

        Optional<Alert> alert = service.evaluateReading(reading(0.12));

        assertThat(alert).hasValueSatisfying(raised -> {
            assertThat(raised.getType()).isEqualTo(AlertType.THRESHOLD_EXCEEDED);
            assertThat(raised.getSeverity()).isEqualTo(AlertSeverity.CRITICAL);
            assertThat(raised.getSensorId()).isEqualTo(SENSOR_ID);
            assertThat(raised.getZone()).isEqualTo("FLOOR-3-NORTH");
        });
    }

    @Test
    void aReadingBelowTheWarningValueRaisesNoAlert() {
        service.configureThreshold(SENSOR_ID, BUILDING_ID, 0.05, 0.10);

        assertThat(service.evaluateReading(reading(0.01))).isEmpty();
        assertThat(alertRepository.saved()).isEmpty();
    }

    @Test
    void aReadingOfASensorWithoutThresholdRaisesNoAlert() {
        assertThat(service.evaluateReading(reading(5.0))).isEmpty();
    }

    @Test
    void aSensorWithAnActiveThresholdAlertDoesNotRaiseAnotherOne() {
        service.configureThreshold(SENSOR_ID, BUILDING_ID, 0.05, 0.10);
        Alert first = service.evaluateReading(reading(0.07)).orElseThrow();

        assertThat(service.evaluateReading(reading(0.12))).isEmpty();

        service.resolveAlert(first.getId(), UUID.randomUUID());
        assertThat(service.evaluateReading(reading(0.12))).isPresent();
    }

    @Test
    void listsTheAlertsOfABuildingFilteredByStatus() {
        Alert open = service.createAlertFromRisk(risk(UUID.randomUUID(), "LOW"));
        Alert acknowledged = service.createAlertFromRisk(risk(UUID.randomUUID(), "HIGH"));
        service.acknowledgeAlert(acknowledged.getId(), null);
        alertRepository.save(AlertFixtures.seismicAlert(UUID.randomUUID(), AlertSeverity.LOW, AlertFixtures.NOW));

        assertThat(service.listAlerts(BUILDING_ID, null)).extracting(Alert::getId)
                .containsExactlyInAnyOrder(open.getId(), acknowledged.getId());
        assertThat(service.listAlerts(BUILDING_ID, AlertStatus.OPEN)).extracting(Alert::getId)
                .containsExactly(open.getId());
    }

    @Test
    void acknowledgesAnAlertOnBehalfOfAUser() {
        Alert alert = service.createAlertFromRisk(risk(UUID.randomUUID(), "MEDIUM"));
        UUID userId = UUID.randomUUID();

        Alert acknowledged = service.acknowledgeAlert(alert.getId(), userId);

        assertThat(acknowledged.getStatus()).isEqualTo(AlertStatus.ACKNOWLEDGED);
        assertThat(acknowledged.getAcknowledgedBy()).isEqualTo(userId);
        assertThat(acknowledged.getAcknowledgedAt()).isEqualTo(AlertFixtures.NOW);
        assertThat(outbox.events).singleElement().isInstanceOfSatisfying(AlertAcknowledged.class, event -> {
            assertThat(event.alertId()).isEqualTo(alert.getId());
            assertThat(event.buildingId()).isEqualTo(BUILDING_ID);
            assertThat(event.userId()).isEqualTo(userId);
            assertThat(event.occurredAt()).isEqualTo(AlertFixtures.NOW);
        });
    }

    @Test
    void resolvingAnAlertAnnouncesWhoResolvedIt() {
        Alert alert = service.createAlertFromRisk(risk(UUID.randomUUID(), "MEDIUM"));
        UUID userId = UUID.randomUUID();

        service.resolveAlert(alert.getId(), userId);

        assertThat(outbox.events).singleElement().isInstanceOfSatisfying(AlertResolved.class, event -> {
            assertThat(event.alertId()).isEqualTo(alert.getId());
            assertThat(event.userId()).isEqualTo(userId);
            assertThat(event.occurredAt()).isEqualTo(AlertFixtures.NOW);
        });
    }

    @Test
    void acknowledgingAnAlertTwiceFails() {
        Alert alert = service.createAlertFromRisk(risk(UUID.randomUUID(), "MEDIUM"));
        service.acknowledgeAlert(alert.getId(), null);

        assertThatThrownBy(() -> service.acknowledgeAlert(alert.getId(), null))
                .isInstanceOf(AlertStateException.class);
        assertThat(outbox.events).as("only the first acknowledgement is announced").hasSize(1);
    }

    @Test
    void failsToGetAnUnknownAlert() {
        UUID unknownId = UUID.randomUUID();

        assertThatThrownBy(() -> service.getAlert(unknownId))
                .isInstanceOf(AlertNotFoundException.class)
                .hasMessage("Alert " + unknownId + " was not found");
    }

    @Test
    void configuresAndThenChangesTheThresholdOfASensor() {
        service.configureThreshold(SENSOR_ID, BUILDING_ID, 0.05, 0.10);

        SensorThreshold changed = service.configureThreshold(SENSOR_ID, BUILDING_ID, 0.03, 0.06);

        assertThat(changed.getWarningValue()).isEqualTo(0.03);
        assertThat(changed.getCriticalValue()).isEqualTo(0.06);
        assertThat(service.listThresholds(BUILDING_ID)).hasSize(1);
    }

    @Test
    void aSensorKeepsTheBuildingOfItsFirstThreshold() {
        service.configureThreshold(SENSOR_ID, BUILDING_ID, 0.05, 0.10);
        UUID otherBuilding = UUID.randomUUID();

        // T11: "not found" for the other building, and the answer never names the building of the sensor.
        assertThatThrownBy(() -> service.configureThreshold(SENSOR_ID, otherBuilding, 0.05, 0.10))
                .isInstanceOf(ThresholdNotFoundException.class)
                .hasMessageNotContaining(BUILDING_ID.toString());
    }

    @Test
    void failsToGetTheThresholdOfASensorWithoutOne() {
        assertThatThrownBy(() -> service.getThreshold(SENSOR_ID))
                .isInstanceOf(ThresholdNotFoundException.class)
                .hasMessage("Sensor " + SENSOR_ID + " has no threshold");
    }
}
