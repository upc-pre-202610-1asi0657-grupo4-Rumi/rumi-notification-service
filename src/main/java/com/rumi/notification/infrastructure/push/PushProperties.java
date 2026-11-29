package com.rumi.notification.infrastructure.push;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;

/**
 * rumi.push.*: the provider (fake or fcm) and the settings of the FCM HTTP v1 adapter. There are no credentials
 * here: {@code credentialsPath} is the path of the service account file inside the container (mounted read only,
 * outside any repository).
 */
@ConfigurationProperties(prefix = "rumi.push")
public record PushProperties(String provider, Fcm fcm) {

    public PushProperties {
        provider = provider == null || provider.isBlank() ? "fake" : provider.trim().toLowerCase(Locale.ROOT);
        fcm = Objects.requireNonNullElseGet(fcm, () -> new Fcm(null, null, null, null, null, false));
    }

    /**
     * @param projectId       Firebase project (FIREBASE_PROJECT_ID)
     * @param credentialsPath service account file (FIREBASE_CREDENTIALS_PATH, a path inside the container)
     * @param baseUrl         FCM endpoint; tests point it to a local stub
     * @param connectTimeout  to open the connection to FCM
     * @param readTimeout     to wait for the answer of FCM
     * @param validateOnly    FCM checks each message without delivering it (a dry run)
     */
    public record Fcm(String projectId, String credentialsPath, String baseUrl, Duration connectTimeout,
                      Duration readTimeout, boolean validateOnly) {

        public Fcm {
            baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://fcm.googleapis.com" : baseUrl;
            connectTimeout = Objects.requireNonNullElse(connectTimeout, Duration.ofSeconds(3));
            readTimeout = Objects.requireNonNullElse(readTimeout, Duration.ofSeconds(5));
        }
    }
}
