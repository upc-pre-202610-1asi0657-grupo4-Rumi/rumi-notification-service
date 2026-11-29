package com.rumi.notification.infrastructure.email;

import com.rumi.notification.application.AlertDispatchPlanner;
import com.rumi.notification.application.AlertDispatchService;
import com.rumi.notification.application.AlertEmailPolicy;
import com.rumi.notification.domain.repository.AlertDispatchRepository;
import com.rumi.notification.domain.repository.AlertRecipientRepository;
import com.rumi.notification.domain.repository.AlertRepository;
import com.rumi.notification.domain.service.AlertEmailComposer;
import com.rumi.notification.domain.service.EmailSender;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Wires the alert emails: the policy (rumi.alerts.email.*), the planner that creates the dispatches of a new
 * alert, the composer of the email and the dispatcher that sends them.
 */
@Configuration
@EnableConfigurationProperties(AlertEmailProperties.class)
public class AlertEmailConfiguration {

    @Bean
    public AlertEmailPolicy alertEmailPolicy(AlertEmailProperties properties) {
        AlertEmailProperties.Dispatch dispatch = properties.dispatch();
        return new AlertEmailPolicy(properties.email().minSeverity(), properties.email().maxDelay(),
                dispatch.maxAttempts(), dispatch.initialBackoff(), dispatch.maxBackoff());
    }

    @Bean
    public AlertDispatchPlanner alertDispatchPlanner(AlertRecipientRepository recipients,
                                                     AlertDispatchRepository dispatches, AlertEmailPolicy policy,
                                                     Clock clock) {
        return new AlertDispatchPlanner(recipients, dispatches, policy, clock);
    }

    @Bean
    public AlertEmailComposer alertEmailComposer(AlertEmailProperties properties) {
        return new TemplateAlertEmailComposer(new EmailTemplates(), properties.appUrl());
    }

    @Bean
    @SuppressWarnings("java:S107")
    public AlertDispatchService alertDispatchService(AlertDispatchRepository dispatches, AlertRepository alerts,
                                                     AlertRecipientRepository recipients,
                                                     AlertEmailComposer composer, EmailSender sender,
                                                     AlertEmailPolicy policy, Clock clock) {
        return new AlertDispatchService(dispatches, alerts, recipients, composer, sender, policy, clock);
    }
}
