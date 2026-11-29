package com.rumi.notification.infrastructure.sms;

import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertSeverity;
import com.rumi.notification.domain.model.AlertType;
import com.rumi.notification.domain.service.AlertSmsComposer;
import com.rumi.notification.domain.service.SmsMessage;

import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * The SMS of an alert, one GSM-7 segment (160 characters) without accents or ñ, so it is never sent as UCS-2 (70
 * characters, twice the cost):
 * <pre>
 * RUMI ALERTA CRITICA 29/11 07:42 (Lima): anomalia detectada por sensor en su edificio. Siga el plan del edificio y
 * a las autoridades. No es alerta oficial.
 * </pre>
 * Every variable part comes from a closed set (the severity, the source of the alert and a date and time of fixed
 * width), so the longest text is known and a test checks every combination. No name of the building (free text of
 * the user, and not needed), no link and no identifier. It never orders an evacuation (T4): it reports an anomaly
 * with its source and time and refers to the plan of the building and the authorities.
 */
public class GsmAlertSmsComposer implements AlertSmsComposer {

    private static final ZoneId LIMA = ZoneId.of("America/Lima");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(LIMA);

    @Override
    public SmsMessage compose(Alert alert, String phone, String idempotencyKey, Duration timeToLive) {
        String text = "RUMI ALERTA " + severity(alert.getSeverity()) + " " + WHEN.format(alert.getOccurredAt())
                + " (Lima): anomalia detectada por " + source(alert.getType())
                + " en su edificio. Siga el plan del edificio y a las autoridades. No es alerta oficial.";
        if (!SmsMessage.isOneGsmSegment(text)) {
            throw new IllegalStateException("The alert SMS no longer fits one GSM-7 segment: " + text.length()
                    + " characters");
        }
        return new SmsMessage(phone, text, timeToLive, idempotencyKey);
    }

    static String severity(AlertSeverity severity) {
        return switch (severity) {
            case CRITICAL -> "CRITICA";
            case HIGH -> "ALTA";
            case MEDIUM -> "MEDIA";
            case LOW -> "BAJA";
        };
    }

    static String source(AlertType type) {
        return switch (type) {
            case THRESHOLD_EXCEEDED -> "sensor";
            case SEISMIC_RISK -> "sensor y IGP";
        };
    }
}
