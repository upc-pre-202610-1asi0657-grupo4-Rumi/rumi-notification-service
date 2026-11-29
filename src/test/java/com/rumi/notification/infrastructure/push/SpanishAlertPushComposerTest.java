package com.rumi.notification.infrastructure.push;

import com.rumi.notification.AlertFixtures;
import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertDevice;
import com.rumi.notification.domain.model.AlertSeverity;
import com.rumi.notification.domain.model.DevicePlatform;
import com.rumi.notification.domain.service.PushMessage;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SpanishAlertPushComposerTest {

    private static final AlertDevice DEVICE = new AlertDevice(UUID.randomUUID(), UUID.randomUUID(),
            "fcm-token-ABC123", DevicePlatform.WEB, AlertFixtures.NOW);

    private final SpanishAlertPushComposer composer = new SpanishAlertPushComposer("https://app.rumi.pe/alerts/");

    @Test
    void aShortSpanishPushThatPointsToThePlanAndNeverOrdersAnEvacuation() {
        Alert alert = AlertFixtures.seismicAlert(AlertSeverity.CRITICAL);

        PushMessage push = composer.compose(alert, DEVICE, "alert:key", Duration.ofMinutes(50));

        assertThat(push.token()).isEqualTo("fcm-token-ABC123");
        assertThat(push.title()).isEqualTo("Rumi · Alerta CRÍTICA");
        assertThat(push.body()).isEqualTo("Anomalía estructural crítica tras un sismo. Siga el plan de su edificio y "
                + "las indicaciones de las autoridades. Rumi complementa al SASPe.");
        assertThat(push.body().toLowerCase()).doesNotContain("evacúe").doesNotContain(alert.getSeismicEventId()
                .toString());
        assertThat(push.data()).containsEntry("alertId", alert.getId().toString())
                .containsEntry("buildingId", alert.getBuildingId().toString())
                .containsEntry("severity", "CRITICAL")
                .containsEntry("type", "SEISMIC_RISK");
        assertThat(push.link()).isEqualTo("https://app.rumi.pe/alerts/" + alert.getId());
        assertThat(push.timeToLive()).isEqualTo(Duration.ofMinutes(50));
        assertThat(push.idempotencyKey()).isEqualTo("alert:key");
    }

    @Test
    void aHighAlertSaysAltaAndAThresholdAlertCarriesNoSensorId() {
        PushMessage high = composer.compose(AlertFixtures.seismicAlert(AlertSeverity.HIGH), DEVICE, "k",
                Duration.ofHours(1));
        PushMessage threshold = composer.compose(AlertFixtures.thresholdAlert(), DEVICE, "k", Duration.ofHours(1));

        assertThat(high.title()).isEqualTo("Rumi · Alerta ALTA");
        assertThat(threshold.body()).startsWith("Lectura fuera de umbral. ")
                .doesNotContain(AlertFixtures.SENSOR_ID.toString());
    }
}
