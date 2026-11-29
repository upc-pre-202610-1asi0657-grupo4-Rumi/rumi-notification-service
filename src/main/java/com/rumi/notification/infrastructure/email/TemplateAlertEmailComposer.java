package com.rumi.notification.infrastructure.email;

import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.model.AlertSeverity;
import com.rumi.notification.domain.service.AlertEmailComposer;
import com.rumi.notification.domain.service.EmailMessage;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/**
 * Writes the alert email from the templates email/alert.html and email/alert.txt: the title and the message of the
 * alert (they already say the source and what to do), when Rumi detected it in Lima time, a link to the alert in
 * the app, the legal notice (Rumi complements SASPe, it is not an official alert) and why the user gets the email
 * (Ley 29733). Neither the address nor the name of the user goes in the body.
 */
public class TemplateAlertEmailComposer implements AlertEmailComposer {

    private static final ZoneId LIMA = ZoneId.of("America/Lima");
    private static final DateTimeFormatter LIMA_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.ROOT);

    private final EmailTemplates templates;
    private final String appUrl;

    public TemplateAlertEmailComposer(EmailTemplates templates, String appUrl) {
        this.templates = templates;
        this.appUrl = appUrl.endsWith("/") ? appUrl.substring(0, appUrl.length() - 1) : appUrl;
    }

    @Override
    public EmailMessage compose(Alert alert, AlertRecipient recipient, String idempotencyKey) {
        String severity = spanishSeverity(alert.getSeverity());
        EmailTemplates.Rendered rendered = templates.render("alert", Map.of(
                "severity", severity,
                "title", alert.getTitle(),
                "message", alert.getMessage(),
                "detectedAt", LIMA_TIME.format(alert.getOccurredAt().atZone(LIMA)),
                "link", appUrl + "/" + alert.getId()));
        String subject = "[Rumi] Alerta " + severity + ": " + alert.getTitle();
        return new EmailMessage(recipient.email(), subject, rendered.html(), rendered.text(), idempotencyKey);
    }

    static String spanishSeverity(AlertSeverity severity) {
        return switch (severity) {
            case CRITICAL -> "CRÍTICA";
            case HIGH -> "ALTA";
            case MEDIUM -> "MEDIA";
            case LOW -> "BAJA";
        };
    }
}
