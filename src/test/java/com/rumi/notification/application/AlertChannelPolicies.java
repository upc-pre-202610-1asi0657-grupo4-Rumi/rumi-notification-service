package com.rumi.notification.application;

import com.rumi.notification.domain.model.AlertSeverity;

import java.time.Duration;

final class AlertChannelPolicies {

    /** The email defaults of application.yml: HIGH and CRITICAL, 1 h, 5 attempts from 5 s up to 5 min. */
    static final AlertChannelPolicy DEFAULT = new AlertChannelPolicy(
            AlertSeverity.HIGH, Duration.ofHours(1), 5, Duration.ofSeconds(5), Duration.ofMinutes(5));

    /** The push defaults of application.yml: HIGH and CRITICAL, 1 h, 5 attempts from 2 s up to 1 min. */
    static final AlertChannelPolicy PUSH = new AlertChannelPolicy(
            AlertSeverity.HIGH, Duration.ofHours(1), 5, Duration.ofSeconds(2), Duration.ofMinutes(1));

    private AlertChannelPolicies() {
    }
}
