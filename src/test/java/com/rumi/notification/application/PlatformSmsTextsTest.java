package com.rumi.notification.application;

import com.rumi.notification.domain.model.PlatformSmsTemplate;
import com.rumi.notification.domain.model.ReportedEarthquake;
import com.rumi.notification.domain.service.SmsMessage;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlatformSmsTextsTest {

    private static final Instant NOW = Instant.parse("2026-11-30T15:00:00Z");

    @Test
    void everyTemplateFitsOneGsmSegment() {
        ReportedEarthquake earthquake = new ReportedEarthquake("2026-0715", 6.3,
                "Ñaña, distrito de Lurigancho-Chosica, provincia de Lima, región Lima, a 15 km al NE de Chaclacayo "
                        + "según el informe preliminar del IGP", -11.9, -76.7, null, NOW, NOW);

        for (PlatformSmsTemplate template : PlatformSmsTemplate.values()) {
            String text = PlatformSmsTexts.compose(template, Map.of("scheduledAt", "2026-12-05T10:00:00-05:00"),
                    earthquake, NOW);
            assertThat(SmsMessage.isOneGsmSegment(text)).as(template.name()).isTrue();
        }
    }

    @Test
    void theReferenceOfTheIgpLosesItsAccentsAndIsCutToFit() {
        ReportedEarthquake earthquake = new ReportedEarthquake("2026-0715", 6.3,
                "Ñaña, Lurigancho-Chosica, región Lima, a 15 km al NE de Chaclacayo según el informe preliminar",
                -11.9, -76.7, null, NOW, NOW);

        String text = PlatformSmsTexts.compose(PlatformSmsTemplate.LATEST_EARTHQUAKE, null, earthquake, NOW);

        assertThat(text).startsWith("Rumi: el IGP reporto un sismo M6.3 el 30/11 a las 10:00, Nana, Lurigancho-Chosica, "
                + "region Lima").endsWith(". Informativo, no es alerta oficial.").hasSizeLessThanOrEqualTo(160);
    }

    @Test
    void cleansTextForGsm() {
        assertThat(PlatformSmsTexts.gsm("Ñaña  — región \"Lima\"; 12°")).isEqualTo("Nana region Lima 12");
    }

    @Test
    void theDrillDateMustBeAnInstantInTheNext90Days() {
        assertThatThrownBy(() -> PlatformSmsTexts.compose(PlatformSmsTemplate.DRILL_SCHEDULED,
                Map.of("scheduledAt", "2026-12-05 10:00"), null, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ISO 8601");
        assertThatThrownBy(() -> PlatformSmsTexts.compose(PlatformSmsTemplate.DRILL_SCHEDULED,
                Map.of("scheduledAt", "2026-11-29T10:00:00-05:00"), null, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("params.scheduledAt must be in the next 90 days");
        assertThatThrownBy(() -> PlatformSmsTexts.compose(PlatformSmsTemplate.DRILL_SCHEDULED,
                Map.of("scheduledAt", "2027-06-01T10:00:00-05:00"), null, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
