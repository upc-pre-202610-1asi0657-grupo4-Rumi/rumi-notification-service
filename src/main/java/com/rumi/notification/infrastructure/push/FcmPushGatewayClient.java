package com.rumi.notification.infrastructure.push;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.rumi.notification.domain.service.PushGatewayClient;
import com.rumi.notification.domain.service.PushMessage;
import com.rumi.notification.domain.service.PushSendException;
import com.rumi.notification.domain.service.PushSendException.Outcome;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

/**
 * PushGatewayClient over Firebase Cloud Messaging HTTP v1 (rumi.push.provider=fcm):
 * {@code POST <base-url>/v1/projects/<project>/messages:send} with an OAuth 2.0 access token of the service account.
 * The legacy FCM API is never used. One request per device, with explicit timeouts.
 * <p>
 * The message carries a notification (title, body), data (alert, building, severity, link), high priority for
 * Android and APNs, and for web push the headers {@code Urgency: high} and {@code TTL}, plus the link to open when
 * it is HTTPS (FCM rejects other links). Errors, by the errorCode of FCM:
 * <ul>
 *   <li>UNREGISTERED, SENDER_ID_MISMATCH, or INVALID_ARGUMENT about the registration token: PERMANENT, and the token
 *       is rejected (the device should be forgotten);</li>
 *   <li>other INVALID_ARGUMENT, THIRD_PARTY_AUTH_ERROR, PERMISSION_DENIED: PERMANENT;</li>
 *   <li>QUOTA_EXCEEDED, UNAVAILABLE, INTERNAL, an expired access token (401 UNAUTHENTICATED), no connection, or no
 *       access token: TRANSIENT, with the Retry-After of FCM when it sends one;</li>
 *   <li>a timeout once the request was sent: UNKNOWN (FCM has no idempotency key).</li>
 * </ul>
 * Neither the token nor the error message of FCM is logged or kept: only the HTTP status and the errorCode.
 */
public class FcmPushGatewayClient implements PushGatewayClient {

    private final HttpClient httpClient;
    private final FcmAccessTokens accessTokens;
    private final ObjectMapper objectMapper;
    private final URI sendUri;
    private final Duration readTimeout;
    private final boolean validateOnly;

    public FcmPushGatewayClient(FcmAccessTokens accessTokens, ObjectMapper objectMapper, PushProperties.Fcm settings) {
        if (settings.projectId() == null || settings.projectId().isBlank()) {
            throw new IllegalStateException("rumi.push.provider=fcm needs FIREBASE_PROJECT_ID");
        }
        this.httpClient = HttpClient.newBuilder().connectTimeout(settings.connectTimeout()).build();
        this.accessTokens = accessTokens;
        this.objectMapper = objectMapper;
        this.sendUri = URI.create(settings.baseUrl().replaceAll("/+$", "") + "/v1/projects/"
                + settings.projectId().trim() + "/messages:send");
        this.readTimeout = settings.readTimeout();
        this.validateOnly = settings.validateOnly();
    }

    @Override
    public String send(PushMessage message) {
        String accessToken = accessToken();
        HttpRequest request = HttpRequest.newBuilder(sendUri)
                .timeout(readTimeout)
                .header("Authorization", "Bearer " + accessToken)
                .header("Content-Type", "application/json; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(body(message), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = exchange(request);
        if (response.statusCode() / 100 == 2) {
            return read(response.body()).path("name").asText("fcm-message");
        }
        throw failure(response);
    }

    String body(PushMessage message) {
        ObjectNode root = objectMapper.createObjectNode();
        if (validateOnly) {
            root.put("validate_only", true);
        }
        ObjectNode fcmMessage = root.putObject("message");
        fcmMessage.put("token", message.token());
        fcmMessage.putObject("notification").put("title", message.title()).put("body", message.body());
        ObjectNode data = fcmMessage.putObject("data");
        message.data().forEach(data::put);
        if (message.link() != null) {
            data.put("link", message.link());
        }
        long ttlSeconds = message.timeToLive().toSeconds();
        fcmMessage.putObject("android").put("priority", "high").put("ttl", ttlSeconds + "s");
        fcmMessage.putObject("apns").putObject("headers").put("apns-priority", "10");
        ObjectNode webpush = fcmMessage.putObject("webpush");
        webpush.putObject("headers").put("Urgency", "high").put("TTL", String.valueOf(ttlSeconds));
        if (message.link() != null && message.link().toLowerCase(Locale.ROOT).startsWith("https://")) {
            webpush.putObject("fcm_options").put("link", message.link());
        }
        try {
            return objectMapper.writeValueAsString(root);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot write the FCM message", exception);
        }
    }

    private String accessToken() {
        try {
            return accessTokens.accessToken();
        } catch (IOException | RuntimeException exception) {
            throw new PushSendException(Outcome.TRANSIENT,
                    "No access token for FCM (" + exception.getClass().getSimpleName() + ")", false, null);
        }
    }

    private HttpResponse<String> exchange(HttpRequest request) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpConnectTimeoutException | ConnectException notConnected) {
            throw new PushSendException(Outcome.TRANSIENT, "No connection to FCM", false, null);
        } catch (HttpTimeoutException noAnswer) {
            throw new PushSendException(Outcome.UNKNOWN, "No answer from FCM within " + readTimeout, false, null);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new PushSendException(Outcome.UNKNOWN, "Interrupted while waiting for FCM", false, null);
        } catch (IOException ioException) {
            throw new PushSendException(Outcome.UNKNOWN,
                    "Connection to FCM failed (" + ioException.getClass().getSimpleName() + ")", false, null);
        }
    }

    private PushSendException failure(HttpResponse<String> response) {
        int status = response.statusCode();
        JsonNode error = read(response.body()).path("error");
        String errorCode = errorCode(error);
        String reason = "FCM " + status + " " + errorCode;
        Duration retryAfter = retryAfter(response);
        return switch (errorCode) {
            case "UNREGISTERED", "SENDER_ID_MISMATCH" -> new PushSendException(Outcome.PERMANENT, reason, true, null);
            case "INVALID_ARGUMENT" -> new PushSendException(Outcome.PERMANENT, reason,
                    error.path("message").asText("").toLowerCase(Locale.ROOT).contains("registration token"), null);
            case "QUOTA_EXCEEDED", "UNAVAILABLE", "INTERNAL", "UNAUTHENTICATED" ->
                    new PushSendException(Outcome.TRANSIENT, reason, false, retryAfter);
            case "THIRD_PARTY_AUTH_ERROR", "PERMISSION_DENIED", "NOT_FOUND" ->
                    new PushSendException(Outcome.PERMANENT, reason, false, null);
            default -> status == 429 || status >= 500
                    ? new PushSendException(Outcome.TRANSIENT, reason, false, retryAfter)
                    : new PushSendException(Outcome.PERMANENT, reason, false, null);
        };
    }

    /** The FcmError code in details when there is one, else the status of the Google API error. */
    private static String errorCode(JsonNode error) {
        for (JsonNode detail : error.path("details")) {
            if (detail.path("@type").asText("").endsWith("google.firebase.fcm.v1.FcmError")
                    && detail.hasNonNull("errorCode")) {
                return detail.get("errorCode").asText();
            }
        }
        return error.path("status").asText("UNKNOWN_ERROR");
    }

    private static Duration retryAfter(HttpResponse<String> response) {
        Optional<String> header = response.headers().firstValue("Retry-After");
        try {
            return header.map(value -> Duration.ofSeconds(Long.parseLong(value.trim()))).orElse(null);
        } catch (NumberFormatException httpDate) {
            return null;
        }
    }

    private JsonNode read(String body) {
        try {
            return body == null || body.isBlank() ? objectMapper.createObjectNode() : objectMapper.readTree(body);
        } catch (IOException notJson) {
            return objectMapper.createObjectNode();
        }
    }
}
