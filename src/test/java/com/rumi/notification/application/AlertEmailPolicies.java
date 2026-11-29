package com.rumi.notification.application;

import com.rumi.notification.domain.model.AlertSeverity;

import java.time.Duration;

final class AlertEmailPolicies {

    /** The defaults of application.yml: HIGH and CRITICAL, 1 h, 5 attempts from 5 s up to 5 min. */
    static final AlertEmailPolicy DEFAULT = new AlertEmailPolicy(
            AlertSeverity.HIGH, Duration.ofHours(1), 5, Duration.ofSeconds(5), Duration.ofMinutes(5));

    private AlertEmailPolicies() {
    }
}
