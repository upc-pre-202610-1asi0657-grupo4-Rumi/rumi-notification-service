package com.rumi.notification.infrastructure.push;

import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertDevice;
import com.rumi.notification.domain.model.AlertSeverity;
import com.rumi.notification.domain.service.AlertPushComposer;
import com.rumi.notification.domain.service.PushMessage;

import java.time.Duration;
import java.util.Map;

/**
 * The push of an alert, short enough for a lock screen:
 * <ul>
 *   <li>title: {@code Rumi · Alerta CRÍTICA} ({@code ALTA} for HIGH);</li>
 *   <li>body: the title of the alert, then "Siga el plan de su edificio y las indicaciones de las autoridades. Rumi
 *       complementa al SASPe." It never orders an evacuation and carries no identifier of sensors or events;</li>
 *   <li>data: alertId, buildingId, severity and type, for the app; the link opens the alert in the app.</li>
 * </ul>
 */
public class SpanishAlertPushComposer implements AlertPushComposer {

    static final String GUIDANCE =
            "Siga el plan de su edificio y las indicaciones de las autoridades. Rumi complementa al SASPe.";

    private final String appUrl;

    public SpanishAlertPushComposer(String appUrl) {
        this.appUrl = appUrl.endsWith("/") ? appUrl.substring(0, appUrl.length() - 1) : appUrl;
    }

    @Override
    public PushMessage compose(Alert alert, AlertDevice device, String idempotencyKey, Duration timeToLive) {
        return new PushMessage(device.token(),
                "Rumi · Alerta " + spanishSeverity(alert.getSeverity()),
                alert.getTitle() + ". " + GUIDANCE,
                Map.of("alertId", alert.getId().toString(),
                        "buildingId", alert.getBuildingId().toString(),
                        "severity", alert.getSeverity().name(),
                        "type", alert.getType().name()),
                appUrl + "/" + alert.getId(),
                timeToLive,
                idempotencyKey);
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
