package com.rumi.notification.infrastructure.sms;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Locale;

/**
 * rumi.sms.*: the provider of the SMS of emergency alerts, fake (default, also when empty) or aws (AWS End User
 * Messaging SMS). There are no credentials here: the aws adapter takes them from the default AWS chain.
 */
@ConfigurationProperties(prefix = "rumi.sms")
public record SmsProperties(String provider) {

    public SmsProperties {
        provider = provider == null || provider.isBlank() ? "fake" : provider.trim().toLowerCase(Locale.ROOT);
    }
}
