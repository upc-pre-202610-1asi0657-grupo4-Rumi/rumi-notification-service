package com.rumi.notification.infrastructure.dispatch;

import com.rumi.notification.application.AlertChannelPolicy;
import com.rumi.notification.application.AlertDispatchPlanner;
import com.rumi.notification.application.AlertDispatchService;
import com.rumi.notification.application.AlertSmsDispatchService;
import com.rumi.notification.application.SmsCaps;
import com.rumi.notification.domain.repository.AlertDeviceRepository;
import com.rumi.notification.domain.repository.AlertDispatchRepository;
import com.rumi.notification.domain.repository.AlertRecipientRepository;
import com.rumi.notification.domain.repository.AlertRepository;
import com.rumi.notification.domain.service.AlertEmailComposer;
import com.rumi.notification.domain.service.AlertPushComposer;
import com.rumi.notification.domain.service.AlertSmsComposer;
import com.rumi.notification.domain.service.EmailSender;
import com.rumi.notification.domain.service.PushGatewayClient;
import com.rumi.notification.domain.service.SmsSender;
import com.rumi.notification.infrastructure.email.EmailTemplates;
import com.rumi.notification.infrastructure.email.TemplateAlertEmailComposer;
import com.rumi.notification.infrastructure.push.SpanishAlertPushComposer;
import com.rumi.notification.infrastructure.sms.GsmAlertSmsComposer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Wires the alert dispatches: the policy of each channel (rumi.alerts.email.*, rumi.alerts.push.* and
 * rumi.alerts.sms.*), the caps on SMS, the planner that creates the dispatches of a new alert, the composers of the
 * email, the push and the SMS, and the dispatchers that send them.
 */
@Configuration
@EnableConfigurationProperties(AlertProperties.class)
public class AlertDispatchConfiguration {

    @Bean
    public AlertChannelPolicy emailChannelPolicy(AlertProperties properties) {
        AlertProperties.Dispatch dispatch = properties.dispatch();
        return new AlertChannelPolicy(properties.email().minSeverity(), properties.email().maxDelay(),
                dispatch.maxAttempts(), dispatch.initialBackoff(), dispatch.maxBackoff());
    }

    @Bean
    public AlertChannelPolicy pushChannelPolicy(AlertProperties properties) {
        AlertProperties.Pace pace = properties.dispatch().push();
        return new AlertChannelPolicy(properties.push().minSeverity(), properties.push().maxDelay(),
                pace.maxAttempts(), pace.initialBackoff(), pace.maxBackoff());
    }

    @Bean
    public AlertChannelPolicy smsChannelPolicy(AlertProperties properties) {
        AlertProperties.SmsPace pace = properties.dispatch().sms();
        return new AlertChannelPolicy(properties.sms().minSeverity(), properties.sms().maxDelay(),
                pace.maxAttempts(), pace.initialBackoff(), pace.maxBackoff());
    }

    @Bean
    public SmsCaps smsCaps(AlertProperties properties) {
        return new SmsCaps(properties.sms().maxPerAlert(), properties.sms().maxPerHour());
    }

    @Bean
    @SuppressWarnings("java:S107")
    public AlertDispatchPlanner alertDispatchPlanner(AlertRecipientRepository recipients,
                                                     AlertDeviceRepository devices,
                                                     AlertDispatchRepository dispatches,
                                                     @Qualifier("emailChannelPolicy") AlertChannelPolicy emailPolicy,
                                                     @Qualifier("pushChannelPolicy") AlertChannelPolicy pushPolicy,
                                                     @Qualifier("smsChannelPolicy") AlertChannelPolicy smsPolicy,
                                                     SmsCaps smsCaps, Clock clock) {
        return new AlertDispatchPlanner(recipients, devices, dispatches, emailPolicy, pushPolicy, smsPolicy, smsCaps,
                clock);
    }

    @Bean
    public AlertEmailComposer alertEmailComposer(AlertProperties properties) {
        return new TemplateAlertEmailComposer(new EmailTemplates(), properties.appUrl());
    }

    @Bean
    public AlertPushComposer alertPushComposer(AlertProperties properties) {
        return new SpanishAlertPushComposer(properties.appUrl());
    }

    @Bean
    public AlertSmsComposer alertSmsComposer() {
        return new GsmAlertSmsComposer();
    }

    @Bean
    @SuppressWarnings("java:S107")
    public AlertSmsDispatchService alertSmsDispatchService(AlertDispatchRepository dispatches, AlertRepository alerts,
                                                           AlertRecipientRepository recipients,
                                                           AlertSmsComposer smsComposer, SmsSender smsSender,
                                                           @Qualifier("smsChannelPolicy") AlertChannelPolicy smsPolicy,
                                                           SmsCaps smsCaps, Clock clock) {
        return new AlertSmsDispatchService(dispatches, alerts, recipients, smsComposer, smsSender, smsPolicy, smsCaps,
                clock);
    }

    @Bean
    @SuppressWarnings("java:S107")
    public AlertDispatchService alertDispatchService(AlertDispatchRepository dispatches, AlertRepository alerts,
                                                     AlertRecipientRepository recipients,
                                                     AlertDeviceRepository devices,
                                                     AlertEmailComposer emailComposer, EmailSender emailSender,
                                                     AlertPushComposer pushComposer, PushGatewayClient pushClient,
                                                     @Qualifier("emailChannelPolicy") AlertChannelPolicy emailPolicy,
                                                     @Qualifier("pushChannelPolicy") AlertChannelPolicy pushPolicy,
                                                     Clock clock) {
        return new AlertDispatchService(dispatches, alerts, recipients, devices, emailComposer, emailSender,
                pushComposer, pushClient, emailPolicy, pushPolicy, clock);
    }
}
