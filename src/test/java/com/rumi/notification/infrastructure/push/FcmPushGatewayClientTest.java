package com.rumi.notification.infrastructure.push;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rumi.notification.domain.service.PushMessage;
import com.rumi.notification.domain.service.PushSendException;
import com.rumi.notification.domain.service.PushSendException.Outcome;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The FCM HTTP v1 adapter against a local stub of FCM (no network, no credentials).
 */
class FcmPushGatewayClientTest {

    private static final String TOKEN = "fcm-registration-token-of-the-browser-ABC123";
    private static final PushMessage MESSAGE = new PushMessage(TOKEN, "Rumi · Alerta CRÍTICA",
            "Anomalía estructural crítica tras un sismo.", Map.of("alertId", "a-1", "severity", "CRITICAL"),
            "https://app.rumi.pe/alerts/a-1", Duration.ofHours(1), "alert:a-1:u-1:d-1");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> path = new AtomicReference<>();
    private HttpServer server;
    private volatile int status;
    private volatile String responseBody;
    private volatile String retryAfter;
    private volatile long delayMillis;

    @BeforeEach
    void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            path.set(exchange.getRequestURI().getPath());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            sleep(delayMillis);
            if (retryAfter != null) {
                exchange.getResponseHeaders().add("Retry-After", retryAfter);
            }
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            } catch (IOException clientGone) {
                // the client gave up (timeout test)
            }
        });
        server.start();
        answer(200, "{\"name\":\"projects/rumi-test/messages/0:1700000000000000%abc\"}");
    }

    @AfterEach
    void stopStub() {
        server.stop(0);
    }

    @Test
    void sendsOneRequestPerDeviceToTheHttpV1EndpointWithTheAccessToken() throws Exception {
        String id = client(false).send(MESSAGE);

        assertThat(id).isEqualTo("projects/rumi-test/messages/0:1700000000000000%abc");
        assertThat(path.get()).isEqualTo("/v1/projects/rumi-test/messages:send");
        assertThat(authorization.get()).isEqualTo("Bearer test-access-token");
        JsonNode body = objectMapper.readTree(requestBody.get());
        assertThat(body.has("validate_only")).isFalse();
        JsonNode message = body.path("message");
        assertThat(message.path("token").asText()).isEqualTo(TOKEN);
        assertThat(message.path("notification").path("title").asText()).isEqualTo("Rumi · Alerta CRÍTICA");
        assertThat(message.path("data").path("alertId").asText()).isEqualTo("a-1");
        assertThat(message.path("data").path("link").asText()).isEqualTo("https://app.rumi.pe/alerts/a-1");
        assertThat(message.path("android").path("priority").asText()).isEqualTo("high");
        assertThat(message.path("android").path("ttl").asText()).isEqualTo("3600s");
        assertThat(message.path("apns").path("headers").path("apns-priority").asText()).isEqualTo("10");
        assertThat(message.path("webpush").path("headers").path("Urgency").asText()).isEqualTo("high");
        assertThat(message.path("webpush").path("headers").path("TTL").asText()).isEqualTo("3600");
        assertThat(message.path("webpush").path("fcm_options").path("link").asText())
                .isEqualTo("https://app.rumi.pe/alerts/a-1");
    }

    @Test
    void anHttpLinkGoesOnlyInTheDataBecauseFcmRejectsItForWebPush() throws Exception {
        PushMessage local = new PushMessage(TOKEN, "t", "b", Map.of(), "http://localhost:4200/alerts/a-1",
                Duration.ofHours(1), "k");

        client(false).send(local);

        JsonNode message = objectMapper.readTree(requestBody.get()).path("message");
        assertThat(message.path("data").path("link").asText()).isEqualTo("http://localhost:4200/alerts/a-1");
        assertThat(message.path("webpush").has("fcm_options")).isFalse();
    }

    @Test
    void validateOnlyAsksFcmToCheckWithoutDelivering() throws Exception {
        client(true).send(MESSAGE);

        assertThat(objectMapper.readTree(requestBody.get()).path("validate_only").asBoolean()).isTrue();
    }

    @Test
    void anUnregisteredTokenIsRejectedForGood() {
        answer(404, fcmError(404, "NOT_FOUND", "UNREGISTERED", "Requested entity was not found."));

        assertFailure(Outcome.PERMANENT, true, "FCM 404 UNREGISTERED");
    }

    @Test
    void aTokenOfAnotherSenderIsRejectedForGood() {
        answer(403, fcmError(403, "PERMISSION_DENIED", "SENDER_ID_MISMATCH", "SenderId mismatch"));

        assertFailure(Outcome.PERMANENT, true, "FCM 403 SENDER_ID_MISMATCH");
    }

    @Test
    void somethingThatIsNotARegistrationTokenIsRejected() {
        answer(400, fcmError(400, "INVALID_ARGUMENT", "INVALID_ARGUMENT",
                "The registration token is not a valid FCM registration token"));

        assertFailure(Outcome.PERMANENT, true, "FCM 400 INVALID_ARGUMENT");
    }

    @Test
    void anotherInvalidArgumentFailsWithoutRejectingTheToken() {
        answer(400, fcmError(400, "INVALID_ARGUMENT", "INVALID_ARGUMENT", "Invalid value at 'message.data'"));

        assertFailure(Outcome.PERMANENT, false, "FCM 400 INVALID_ARGUMENT");
    }

    @Test
    void theQuotaIsRetriedAfterTheWaitFcmAsksFor() {
        answer(429, fcmError(429, "RESOURCE_EXHAUSTED", "QUOTA_EXCEEDED", "Quota exceeded"));
        retryAfter = "30";

        PushSendException failure = assertFailure(Outcome.TRANSIENT, false, "FCM 429 QUOTA_EXCEEDED");
        assertThat(failure.retryAfter()).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void anUnavailableFcmIsRetried() {
        answer(503, fcmError(503, "UNAVAILABLE", "UNAVAILABLE", "The service is currently unavailable."));

        assertFailure(Outcome.TRANSIENT, false, "FCM 503 UNAVAILABLE");
    }

    @Test
    void anExpiredAccessTokenIsRetried() {
        answer(401, "{\"error\":{\"code\":401,\"message\":\"Request had invalid authentication credentials.\","
                + "\"status\":\"UNAUTHENTICATED\"}}");

        assertFailure(Outcome.TRANSIENT, false, "FCM 401 UNAUTHENTICATED");
    }

    @Test
    void aWebPushCredentialProblemIsPermanent() {
        answer(401, fcmError(401, "UNAUTHENTICATED", "THIRD_PARTY_AUTH_ERROR", "Auth error from APNS or Web Push"));

        assertFailure(Outcome.PERMANENT, false, "FCM 401 THIRD_PARTY_AUTH_ERROR");
    }

    @Test
    void noAnswerWithinTheReadTimeoutIsUnknownSoItIsNotSentTwice() {
        delayMillis = 1500;

        assertFailure(Outcome.UNKNOWN, false, "No answer from FCM");
    }

    @Test
    void noConnectionIsRetried() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        FcmPushGatewayClient unreachable = new FcmPushGatewayClient(() -> "test-access-token", objectMapper,
                new PushProperties.Fcm("rumi-test", null, "http://127.0.0.1:" + closedPort, Duration.ofSeconds(1),
                        Duration.ofSeconds(1), false));

        assertThatThrownBy(() -> unreachable.send(MESSAGE))
                .isInstanceOfSatisfying(PushSendException.class, failure -> {
                    assertThat(failure.outcome()).isEqualTo(Outcome.TRANSIENT);
                    assertThat(failure.getMessage()).doesNotContain(TOKEN);
                });
    }

    @Test
    void noAccessTokenIsRetried() {
        FcmPushGatewayClient withoutToken = new FcmPushGatewayClient(() -> {
            throw new IOException("oauth2.googleapis.com unreachable");
        }, objectMapper, settings(false));

        assertThatThrownBy(() -> withoutToken.send(MESSAGE))
                .isInstanceOfSatisfying(PushSendException.class,
                        failure -> assertThat(failure.outcome()).isEqualTo(Outcome.TRANSIENT));
        assertThat(requestBody.get()).isNull();
    }

    @Test
    void aProjectIdIsRequired() {
        PushProperties.Fcm withoutProject = new PushProperties.Fcm(" ", null, null, null, null, false);

        assertThatThrownBy(() -> new FcmPushGatewayClient(() -> "t", objectMapper, withoutProject))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("rumi.push.provider=fcm needs FIREBASE_PROJECT_ID");
    }

    @Test
    void theMessageNeverPrintsTheToken() {
        assertThat(MESSAGE.toString()).contains("…ABC123").doesNotContain(TOKEN);
    }

    private PushSendException assertFailure(Outcome outcome, boolean tokenRejected, String reason) {
        AtomicReference<PushSendException> caught = new AtomicReference<>();
        assertThatThrownBy(() -> client(false).send(MESSAGE))
                .isInstanceOfSatisfying(PushSendException.class, failure -> {
                    caught.set(failure);
                    assertThat(failure.outcome()).isEqualTo(outcome);
                    assertThat(failure.tokenRejected()).isEqualTo(tokenRejected);
                    assertThat(failure.getMessage()).startsWith(reason).doesNotContain(TOKEN);
                });
        return caught.get();
    }

    private FcmPushGatewayClient client(boolean validateOnly) {
        return new FcmPushGatewayClient(() -> "test-access-token", objectMapper, settings(validateOnly));
    }

    private PushProperties.Fcm settings(boolean validateOnly) {
        return new PushProperties.Fcm("rumi-test", null, "http://127.0.0.1:" + server.getAddress().getPort(),
                Duration.ofSeconds(2), Duration.ofSeconds(1), validateOnly);
    }

    private void answer(int status, String body) {
        this.status = status;
        this.responseBody = body;
    }

    private static String fcmError(int code, String status, String errorCode, String message) {
        return "{\"error\":{\"code\":" + code + ",\"message\":\"" + message + "\",\"status\":\"" + status
                + "\",\"details\":[{\"@type\":\"type.googleapis.com/google.firebase.fcm.v1.FcmError\","
                + "\"errorCode\":\"" + errorCode + "\"}]}}";
    }

    private static void sleep(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
