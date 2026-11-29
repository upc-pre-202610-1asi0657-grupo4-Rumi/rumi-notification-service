package com.rumi.notification.infrastructure.sms;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;

/**
 * rumi.sms.*: the provider of the SMS of emergency alerts, fake (default, also when empty) or aws (AWS End User
 * Messaging SMS), and the settings of the aws adapter. There are no credentials here: the aws adapter takes them from
 * the default AWS chain.
 */
@ConfigurationProperties(prefix = "rumi.sms")
public record SmsProperties(String provider, Aws aws) {

    public SmsProperties {
        provider = provider == null || provider.isBlank() ? "fake" : provider.trim().toLowerCase(Locale.ROOT);
        aws = Objects.requireNonNullElseGet(aws, () -> new Aws(null, null, null, null, null));
    }

    /**
     * @param region                 AWS region of End User Messaging SMS (AWS_REGION, us-east-1 by default)
     * @param maxPrice               maximum price per SMS in USD (MaxPrice); empty sends at any price
     * @param connectTimeout         to open the connection to AWS
     * @param apiCallAttemptTimeout  for one attempt; past it the SMS is UNKNOWN (it may have been sent)
     * @param apiCallTimeout         for the whole call
     */
    public record Aws(String region, String maxPrice, Duration connectTimeout, Duration apiCallAttemptTimeout,
                      Duration apiCallTimeout) {

        public Aws {
            region = region == null || region.isBlank() ? "us-east-1" : region.trim();
            maxPrice = maxPrice == null || maxPrice.isBlank() ? null : maxPrice.trim();
            connectTimeout = Objects.requireNonNullElse(connectTimeout, Duration.ofSeconds(3));
            apiCallAttemptTimeout = Objects.requireNonNullElse(apiCallAttemptTimeout, Duration.ofSeconds(5));
            apiCallTimeout = Objects.requireNonNullElse(apiCallTimeout, Duration.ofSeconds(10));
        }
    }
}
