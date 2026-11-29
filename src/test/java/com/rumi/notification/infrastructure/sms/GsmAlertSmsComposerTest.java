package com.rumi.notification.infrastructure.sms;

import com.rumi.notification.AlertFixtures;
import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertSeverity;
import com.rumi.notification.domain.model.AlertType;
import com.rumi.notification.domain.service.SmsMessage;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class GsmAlertSmsComposerTest {

    private static final String MOBILE = "+51987654321";
    private static final Duration TTL = Duration.ofMinutes(50);
    /** 23:59 in Lima on the 31st of December: the widest date and time (all digits two wide anyway). */
    private static final Instant WIDEST = Instant.parse("2027-01-01T04:59:00Z");

    private final GsmAlertSmsComposer composer = new GsmAlertSmsComposer();

    @Test
    void writesTheAnomalyWithItsSourceAndTimeInLimaWithoutOrderingAnEvacuation() {
        SmsMessage message = composer.compose(AlertFixtures.thresholdAlert(), MOBILE, "alert:a:u:sms", TTL);

        assertThat(message.text()).isEqualTo("RUMI ALERTA CRITICA 30/10 09:32 (Lima): anomalia detectada por sensor "
                + "en su edificio. Siga el plan del edificio y a las autoridades. No es alerta oficial.");
        assertThat(message.to()).isEqualTo(MOBILE);
        assertThat(message.timeToLive()).isEqualTo(TTL);
        assertThat(message.idempotencyKey()).isEqualTo("alert:a:u:sms");
        assertThat(message.text().toLowerCase()).doesNotContain("evac");
    }

    @Test
    void aSeismicRiskAlertNamesTheSensorsAndTheIgp() {
        SmsMessage message = composer.compose(AlertFixtures.seismicAlert(AlertSeverity.CRITICAL), MOBILE, "key", TTL);

        assertThat(message.text()).contains("anomalia detectada por sensor y IGP en su edificio");
    }

    /**
     * Every variable part comes from a closed set: every severity and every source at the widest date and time
     * must fit one GSM-7 segment of 160 characters with no accents, or the SMS would cost two (or become UCS-2).
     */
    @Test
    void everyPossibleTextFitsOneGsm7SegmentWithoutAccents() {
        int longest = 0;
        for (AlertType type : AlertType.values()) {
            for (AlertSeverity severity : AlertSeverity.values()) {
                String text = composer.compose(alert(type, severity), MOBILE, "key", TTL).text();
                assertThat(text).as("%s %s", type, severity).hasSizeLessThanOrEqualTo(SmsMessage.MAX_LENGTH)
                        .matches("[A-Za-z0-9 .,:()/+-]+");
                longest = Math.max(longest, text.length());
            }
        }
        assertThat(longest).as("the longest text (CRITICAL, sensor y IGP)").isEqualTo(160);
    }

    private static Alert alert(AlertType type, AlertSeverity severity) {
        return type == AlertType.SEISMIC_RISK
                ? Alert.fromSeismicRisk(UUID.randomUUID(), AlertFixtures.BUILDING_ID, UUID.randomUUID(),
                UUID.randomUUID(), severity, WIDEST, WIDEST)
                : Alert.fromThresholdExceeded(UUID.randomUUID(), AlertFixtures.threshold(), severity, "FLOOR-3",
                0.12, WIDEST, WIDEST);
    }
}
