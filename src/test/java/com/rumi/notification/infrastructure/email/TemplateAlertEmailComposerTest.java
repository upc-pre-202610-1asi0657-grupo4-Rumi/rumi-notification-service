package com.rumi.notification.infrastructure.email;

import com.rumi.notification.AlertFixtures;
import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.model.AlertSeverity;
import com.rumi.notification.domain.service.EmailMessage;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TemplateAlertEmailComposerTest {

    private static final AlertRecipient RECIPIENT =
            new AlertRecipient(UUID.randomUUID(), AlertFixtures.BUILDING_ID, "luis.quispe@rumi.pe");

    private final TemplateAlertEmailComposer composer =
            new TemplateAlertEmailComposer(new EmailTemplates(), "http://localhost:4200/alerts/");

    @Test
    void writesTheCriticalAlertInSpanishWithTheLegalNotice() {
        Alert alert = AlertFixtures.seismicAlert(AlertSeverity.CRITICAL);

        EmailMessage email = composer.compose(alert, RECIPIENT, "alert:key");

        assertThat(email.to()).isEqualTo("luis.quispe@rumi.pe");
        assertThat(email.idempotencyKey()).isEqualTo("alert:key");
        assertThat(email.subject()).isEqualTo("[Rumi] Alerta CRÍTICA: Anomalía estructural crítica tras un sismo");
        assertThat(email.textBody())
                .contains("ALERTA CRÍTICA · TU EDIFICIO")
                .contains(alert.getMessage())
                // CALCULATED_AT 2026-10-30T14:32:00Z is 09:32 in Lima.
                .contains("Detectado por Rumi: 30/10/2026 09:32 (hora de Lima).")
                .contains("Ver la alerta en Rumi: http://localhost:4200/alerts/" + alert.getId())
                .contains("Rumi complementa al SASPe; no es una alerta oficial.")
                .contains("siga el plan de su edificio")
                .contains("Tu correo se usa solo para enviarte\nalertas de seguridad.")
                .doesNotContain("{{")
                .doesNotContain("luis.quispe");
        assertThat(email.htmlBody())
                .contains("<html lang=\"es\">")
                .contains("href=\"http://localhost:4200/alerts/" + alert.getId() + "\"")
                .contains("Rumi complementa al SASPe; no es una alerta oficial.")
                .doesNotContain("{{");
    }

    @Test
    void aHighAlertSaysAlta() {
        EmailMessage email = composer.compose(AlertFixtures.thresholdAlert(), RECIPIENT, "alert:key");

        assertThat(composer.compose(AlertFixtures.seismicAlert(AlertSeverity.HIGH), RECIPIENT, "k").subject())
                .startsWith("[Rumi] Alerta ALTA: ");
        assertThat(email.subject()).isEqualTo("[Rumi] Alerta CRÍTICA: Lectura fuera de umbral");
    }

    @Test
    void theHtmlVersionEscapesTheValues() {
        EmailTemplates.Rendered rendered = new EmailTemplates().render("alert", Map.of(
                "severity", "ALTA", "title", "Zona <b>norte</b>", "message", "a & b",
                "detectedAt", "30/10/2026 09:32", "link", "http://x/alerts/1?a=1&b=2"));

        assertThat(rendered.html())
                .contains("Zona &lt;b&gt;norte&lt;/b&gt;")
                .contains("a &amp; b")
                .contains("href=\"http://x/alerts/1?a=1&amp;b=2\"");
        assertThat(rendered.text()).contains("Zona <b>norte</b>").contains("a & b");
    }

    @Test
    void failsWhenAVariableHasNoValue() {
        Map<String, String> values = Map.of("severity", "ALTA");

        assertThatThrownBy(() -> new EmailTemplates().render("alert", values))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("No value for {{");
    }
}
