package com.rumi.notification.infrastructure.email;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * rumi.email.*: the provider (fake, smtp or ses), the sender address and the settings of each adapter. There are
 * no credentials here: SMTP to Mailpit needs none and SES takes them from the default AWS chain.
 */
@ConfigurationProperties(prefix = "rumi.email")
public record EmailProperties(String provider, String from, Smtp smtp, Ses ses) {

    public EmailProperties {
        provider = provider == null || provider.isBlank() ? "fake" : provider.trim().toLowerCase();
        if (from == null || from.isBlank()) {
            throw new IllegalStateException("rumi.email.from is not set");
        }
        smtp = smtp == null ? new Smtp(null, 0, null, null) : smtp;
        ses = ses == null ? new Ses(null, null, null, null) : ses;
    }

    public record Smtp(String host, int port, Duration connectTimeout, Duration readTimeout) {
        public Smtp {
            host = host == null || host.isBlank() ? "localhost" : host;
            port = port <= 0 ? 1025 : port;
            connectTimeout = connectTimeout == null ? Duration.ofSeconds(3) : connectTimeout;
            readTimeout = readTimeout == null ? Duration.ofSeconds(5) : readTimeout;
        }
    }

    /** configurationSet is optional (bounces and complaints to SNS or CloudWatch). */
    public record Ses(String region, String configurationSet, Duration apiCallTimeout,
                      Duration apiCallAttemptTimeout) {
        public Ses {
            region = region == null || region.isBlank() ? "us-east-1" : region;
            apiCallTimeout = apiCallTimeout == null ? Duration.ofSeconds(10) : apiCallTimeout;
            apiCallAttemptTimeout = apiCallAttemptTimeout == null ? Duration.ofSeconds(5) : apiCallAttemptTimeout;
        }
    }
}
