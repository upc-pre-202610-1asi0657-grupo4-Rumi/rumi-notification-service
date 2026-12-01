package com.rumi.notification.application;

import com.rumi.notification.domain.model.PlatformSmsStateException;
import com.rumi.notification.domain.model.PlatformSmsTemplate;
import com.rumi.notification.domain.model.ReportedEarthquake;
import com.rumi.notification.domain.service.SmsMessage;

import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;

/**
 * The canonical texts of the platform SMS (T10e). Every text fits one GSM-7 segment with the characters of
 * {@link SmsMessage} (no accents, no ñ), so the provider never splits it or turns it into UCS-2. Dates and times are
 * in Lima. The earthquake text says it is information and not an official alert (Rumi complements the SASPe).
 */
public final class PlatformSmsTexts {

    static final ZoneId LIMA = ZoneId.of("America/Lima");
    static final Duration MAX_DRILL_AHEAD = Duration.ofDays(90);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT);
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("dd/MM", Locale.ROOT);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);

    static final String CHANNEL_TEST = "Rumi: mensaje de prueba del canal SMS de la plataforma. No requiere ninguna "
            + "accion.";

    private PlatformSmsTexts() {
    }

    /**
     * @param params     DRILL_SCHEDULED needs scheduledAt (ISO 8601 instant, in the next 90 days); the others none
     * @param earthquake the latest earthquake reported by the IGP, or null
     */
    static String compose(PlatformSmsTemplate template, Map<String, String> params, ReportedEarthquake earthquake,
                          Instant now) {
        String text = switch (template) {
            case CHANNEL_TEST -> CHANNEL_TEST;
            case DRILL_SCHEDULED -> drill(scheduledAt(params, now));
            case LATEST_EARTHQUAKE -> earthquake(earthquake);
        };
        if (!SmsMessage.isOneGsmSegment(text)) {
            throw new IllegalStateException("The text of " + template + " does not fit one GSM-7 segment");
        }
        return text;
    }

    private static String drill(Instant scheduledAt) {
        ZonedDateTime local = scheduledAt.atZone(LIMA);
        return "Rumi: simulacro de sismo programado el " + DATE.format(local) + " a las " + TIME.format(local)
                + " (hora de Lima). Revisa el plan de evacuacion de tu edificio.";
    }

    private static String earthquake(ReportedEarthquake earthquake) {
        if (earthquake == null) {
            throw new PlatformSmsStateException("The IGP has not reported an earthquake yet");
        }
        ZonedDateTime local = earthquake.occurredAt().atZone(LIMA);
        String head = "Rumi: el IGP reporto un sismo M" + String.format(Locale.ROOT, "%.1f", earthquake.magnitude())
                + " el " + SHORT_DATE.format(local) + " a las " + TIME.format(local) + ", ";
        String tail = ". Informativo, no es alerta oficial.";
        String reference = gsm(earthquake.reference());
        int room = SmsMessage.MAX_LENGTH - head.length() - tail.length();
        if (reference.length() > room) {
            reference = reference.substring(0, Math.max(0, room)).strip();
        }
        return head + reference + tail;
    }

    private static Instant scheduledAt(Map<String, String> params, Instant now) {
        String value = params == null ? null : params.get("scheduledAt");
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("DRILL_SCHEDULED needs params.scheduledAt (ISO 8601)");
        }
        Instant scheduledAt;
        try {
            scheduledAt = OffsetDateTime.parse(value.trim()).toInstant();
        } catch (DateTimeParseException invalid) {
            throw new IllegalArgumentException("params.scheduledAt must be an ISO 8601 date and time with offset, "
                    + "for example 2026-12-05T10:00:00-05:00");
        }
        if (!scheduledAt.isAfter(now) || scheduledAt.isAfter(now.plus(MAX_DRILL_AHEAD))) {
            throw new IllegalArgumentException("params.scheduledAt must be in the next 90 days");
        }
        return scheduledAt;
    }

    /** Only the characters of a safe GSM-7 SMS: accents removed, ñ as n, anything else as a space. */
    static String gsm(String value) {
        String plain = Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return plain.replaceAll("[^A-Za-z0-9 .,:()/+-]", " ").replaceAll(" {2,}", " ").strip();
    }
}
