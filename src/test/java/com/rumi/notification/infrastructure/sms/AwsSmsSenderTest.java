package com.rumi.notification.infrastructure.sms;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rumi.notification.domain.service.SmsMessage;
import com.rumi.notification.domain.service.SmsSendException;
import com.rumi.notification.domain.service.SmsSendException.Outcome;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.awscore.retry.AwsRetryStrategy;
import software.amazon.awssdk.http.apache.ApacheHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.pinpointsmsvoicev2.PinpointSmsVoiceV2Client;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The AWS End User Messaging SMS adapter against a local HTTP stub of the pinpoint-sms-voice-v2 API (JSON 1.0
 * protocol): the real SDK client writes the request and reads the answers and the errors, with their Reason. No
 * network and no credentials (a fixed fake key signs the requests to the stub).
 */
@ExtendWith(OutputCaptureExtension.class)
class AwsSmsSenderTest {

    private static final String MOBILE = "+51987654321";
    private static final SmsMessage MESSAGE = new SmsMessage(MOBILE, "RUMI ALERTA CRITICA 30/10 09:32 (Lima)",
            Duration.ofMinutes(50), "alert:a:u:sms");

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final List<JsonNode> requests = new ArrayList<>();
    private final List<String> targets = new ArrayList<>();
    private HttpServer server;
    private int status;
    private String body;
    private String errorType;
    private long delayMillis;

    @BeforeEach
    void startTheStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(objectMapper.readTree(exchange.getRequestBody()));
            targets.add(exchange.getRequestHeaders().getFirst("X-Amz-Target"));
            if (delayMillis > 0) {
                sleep(delayMillis);
            }
            byte[] answer = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/x-amz-json-1.0");
            if (errorType != null) {
                exchange.getResponseHeaders().add("x-amzn-ErrorType", errorType);
            }
            exchange.sendResponseHeaders(status, answer.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(answer);
            }
        });
        server.start();
        answer(200, null, "{\"MessageId\":\"aws-message-1\"}");
    }

    @AfterEach
    void stopTheStub() {
        server.stop(0);
    }

    @Test
    void sendsATransactionalSmsWithoutOriginationIdentityAndKeepsTheMessageId() {
        String messageId = sender("0.05000").send(MESSAGE);

        assertThat(messageId).isEqualTo("aws-message-1");
        assertThat(targets).containsExactly("PinpointSMSVoiceV2.SendTextMessage");
        JsonNode request = requests.getFirst();
        assertThat(request.path("DestinationPhoneNumber").asText()).isEqualTo(MOBILE);
        assertThat(request.path("MessageBody").asText()).isEqualTo(MESSAGE.text());
        assertThat(request.path("MessageType").asText()).isEqualTo("TRANSACTIONAL");
        assertThat(request.path("TimeToLive").asInt()).isEqualTo(3000);
        assertThat(request.path("MaxPrice").asText()).isEqualTo("0.05000");
        assertThat(request.has("OriginationIdentity")).isFalse();
        assertThat(request.has("Context")).as("no ids of users leave Rumi").isFalse();
    }

    @Test
    void theMaximumPriceIsOptionalAndTheTimeToLiveStaysInTheRangeOfAws() {
        sender(" ").send(new SmsMessage(MOBILE, "Hola", Duration.ofSeconds(1), "key"));

        assertThat(requests.getFirst().has("MaxPrice")).isFalse();
        assertThat(requests.getFirst().path("TimeToLive").asInt()).isEqualTo(5);
    }

    @ParameterizedTest
    @CsvSource({
            "400, ThrottlingException, , TRANSIENT, ThrottlingException",
            "500, InternalServerException, , TRANSIENT, InternalServerException",
            "400, ConflictException, DESTINATION_PHONE_NUMBER_NOT_VERIFIED, PERMANENT, ConflictException:DESTINATION_PHONE_NUMBER_NOT_VERIFIED",
            "400, ConflictException, DESTINATION_PHONE_NUMBER_OPTED_OUT, PERMANENT, ConflictException:DESTINATION_PHONE_NUMBER_OPTED_OUT",
            "400, ValidationException, DESTINATION_COUNTRY_BLOCKED, PERMANENT, ValidationException:DESTINATION_COUNTRY_BLOCKED",
            "400, ValidationException, INVALID_PARAMETER, PERMANENT, ValidationException:INVALID_PARAMETER",
            "400, ValidationException, PRICE_OVER_THRESHOLD, PERMANENT, ValidationException:PRICE_OVER_THRESHOLD",
            "400, ServiceQuotaExceededException, MONTHLY_SPEND_LIMIT_REACHED_FOR_TEXT, PERMANENT, ServiceQuotaExceededException:MONTHLY_SPEND_LIMIT_REACHED_FOR_TEXT",
            "400, AccessDeniedException, ACCOUNT_DISABLED, PERMANENT, AccessDeniedException:ACCOUNT_DISABLED",
            "400, ResourceNotFoundException, , PERMANENT, ResourceNotFoundException"
    })
    void mapsEachErrorOfAwsByItsExceptionAndReason(int httpStatus, String type, String reason, Outcome outcome,
                                                   String expectedReason, CapturedOutput output) {
        answer(httpStatus, type, "{\"__type\":\"" + type + "\",\"Message\":\"The number " + MOBILE + " cannot be "
                + "used\"" + (reason == null ? "" : ",\"Reason\":\"" + reason + "\"") + "}");

        assertThatThrownBy(() -> sender(null).send(MESSAGE))
                .isInstanceOfSatisfying(SmsSendException.class, failure -> {
                    assertThat(failure.outcome()).isEqualTo(outcome);
                    assertThat(failure.getMessage()).isEqualTo(expectedReason).doesNotContain(MOBILE);
                });
        assertThat(requests).as("one attempt: the SDK does not retry").hasSize(1);
        assertThat(output.getAll()).doesNotContain(MOBILE);
    }

    @Test
    void theSpendLimitAndMissingPermissionsLeaveAWarning(CapturedOutput output) {
        answer(400, "ServiceQuotaExceededException", "{\"__type\":\"ServiceQuotaExceededException\","
                + "\"Message\":\"limit\",\"Reason\":\"MONTHLY_SPEND_LIMIT_REACHED_FOR_TEXT\"}");
        assertThatThrownBy(() -> sender(null).send(MESSAGE)).isInstanceOf(SmsSendException.class);

        answer(400, "AccessDeniedException", "{\"__type\":\"AccessDeniedException\",\"Message\":\"denied\"}");
        assertThatThrownBy(() -> sender(null).send(MESSAGE)).isInstanceOf(SmsSendException.class);

        assertThat(output.getOut()).contains("monthly spend limit for SMS was reached")
                .contains("sms-voice:SendTextMessage");
    }

    @Test
    void aTimeoutAfterSendingIsUnknown() {
        delayMillis = 1500;

        assertThatThrownBy(() -> sender(null, Duration.ofMillis(500)).send(MESSAGE))
                .isInstanceOfSatisfying(SmsSendException.class,
                        failure -> assertThat(failure.outcome()).isEqualTo(Outcome.UNKNOWN));
    }

    @Test
    void noConnectionIsTransient() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        AwsSmsSender unreachable = new AwsSmsSender(client(URI.create("http://127.0.0.1:" + closedPort),
                Duration.ofSeconds(2)), null);

        assertThatThrownBy(() -> unreachable.send(MESSAGE))
                .isInstanceOfSatisfying(SmsSendException.class,
                        failure -> assertThat(failure.outcome()).isEqualTo(Outcome.TRANSIENT));
    }

    private void answer(int httpStatus, String type, String json) {
        this.status = httpStatus;
        this.errorType = type;
        this.body = json;
    }

    private AwsSmsSender sender(String maxPrice) {
        return sender(maxPrice, Duration.ofSeconds(2));
    }

    private AwsSmsSender sender(String maxPrice, Duration attemptTimeout) {
        return new AwsSmsSender(client(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                attemptTimeout), maxPrice);
    }

    /** Same settings as SmsConfiguration (no SDK retries), pointed to the stub with a fake key. */
    private static PinpointSmsVoiceV2Client client(URI endpoint, Duration attemptTimeout) {
        return PinpointSmsVoiceV2Client.builder()
                .region(Region.US_EAST_1)
                .endpointOverride(endpoint)
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create("AKIDTESTSTUBONLY", "test-secret-stub-only")))
                .httpClientBuilder(ApacheHttpClient.builder().connectionTimeout(Duration.ofSeconds(1)))
                .overrideConfiguration(override -> override
                        .apiCallAttemptTimeout(attemptTimeout)
                        .apiCallTimeout(attemptTimeout.plusSeconds(1))
                        .retryStrategy(AwsRetryStrategy.doNotRetry()))
                .build();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
