package com.rumi.notification.domain.service;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * A push notification for one device. {@code token} is the Firebase token of the device: a bearer secret for push,
 * so {@link #toString()} shows only its last characters. {@code link} is the page the notification opens (FCM only
 * accepts HTTPS links for web push; others go only in {@code data}). {@code timeToLive} is how long FCM keeps trying
 * to deliver it.
 */
public record PushMessage(String token, String title, String body, Map<String, String> data, String link,
                          Duration timeToLive, String idempotencyKey) {

    public PushMessage {
        requireText(token, "Device token");
        requireText(title, "Title");
        requireText(body, "Body");
        data = Map.copyOf(Objects.requireNonNull(data, "Data is required"));
        Objects.requireNonNull(timeToLive, "Time to live is required");
        requireText(idempotencyKey, "Idempotency key");
    }

    public String maskedToken() {
        return mask(token);
    }

    /** {@code …} and the last 6 characters, enough to tell two devices apart in a log. */
    public static String mask(String token) {
        return token == null || token.length() <= 6 ? "…" : "…" + token.substring(token.length() - 6);
    }

    @Override
    public String toString() {
        return "PushMessage[token=" + maskedToken() + ", idempotencyKey=" + idempotencyKey + "]";
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name + " is required");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
