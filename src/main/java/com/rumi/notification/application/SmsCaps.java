package com.rumi.notification.application;

/**
 * Caps on the SMS of alerts, so that a bug or a burst of alerts cannot empty the balance of the provider.
 *
 * @param maxPerAlert SMS per alert; the other recipients of that alert get a SKIPPED dispatch (SMS_ALERT_CAP)
 * @param maxPerHour  SMS sent (or maybe sent: UNKNOWN) in the last hour, across all alerts and instances; past it a
 *                    due SMS is SKIPPED (SMS_HOURLY_CAP)
 */
public record SmsCaps(int maxPerAlert, int maxPerHour) {

    public SmsCaps {
        if (maxPerAlert < 0 || maxPerHour < 0) {
            throw new IllegalArgumentException("SMS caps cannot be negative");
        }
    }
}
