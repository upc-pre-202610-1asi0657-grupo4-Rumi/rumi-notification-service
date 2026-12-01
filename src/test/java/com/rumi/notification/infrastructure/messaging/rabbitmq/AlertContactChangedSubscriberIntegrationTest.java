package com.rumi.notification.infrastructure.messaging.rabbitmq;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The AlertContactChanged listener on a real RabbitMQ and PostgreSQL (tables of docs/schema.sql), with the JSON
 * rumi-iam-service publishes. The exchange is declared by Notification itself: this test never starts IAM.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ExtendWith(OutputCaptureExtension.class)
class AlertContactChangedSubscriberIntegrationTest {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("notificationsdb");
    private static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3.13-management");
    private static final UUID BUILDING_A = UUID.fromString("7a9b3c1d-2e4f-4b6a-8c0d-1e2f3a4b5c6d");
    private static final UUID BUILDING_B = UUID.fromString("1f2e3d4c-5b6a-4978-8695-a4b3c2d1e0f9");
    private static final String EMAIL = "luis.quispe@rumi.pe";

    static {
        POSTGRES.start();
        RABBIT.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.sql.init.mode", () -> "always");
        registry.add("spring.sql.init.schema-locations", () -> "file:docs/schema.sql");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
        registry.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        registry.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
    }

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void startClean() {
        jdbcTemplate.update("DELETE FROM alert_recipients");
        jdbcTemplate.update("DELETE FROM alert_contact_versions");
        jdbcTemplate.update("DELETE FROM alert_devices");
        while (rabbitTemplate.receive(AlertContactMessagingConfiguration.ALERT_CONTACT_CHANGED_DLQ) != null) {
            // drain the dead letters of earlier tests
        }
    }

    @Test
    void keepsTheRecipientsOfTheUserEvenWhenTheEventArrivesTwice(CapturedOutput output) {
        UUID userId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String event = event(eventId, userId, "[\"" + BUILDING_A + "\",\"" + BUILDING_B + "\"]",
                "\"" + EMAIL + "\"", "2026-11-28T06:00:00Z");

        publish(event);
        publish(event);

        awaitUntil(() -> output.getOut().contains("AlertContactChanged " + eventId + " is not newer"));
        assertThat(recipientsOf(userId)).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject("SELECT last_event_id FROM alert_contact_versions WHERE user_id = ?",
                UUID.class, userId)).isEqualTo(eventId);
        assertThat(output.getAll()).as("the address never reaches the log").doesNotContain(EMAIL);
        assertThat(rabbitTemplate.receive(AlertContactMessagingConfiguration.ALERT_CONTACT_CHANGED_DLQ)).isNull();
    }

    @Test
    void keepsTheDevicesAndMovesATokenOnlyToANewerOwner(CapturedOutput output) {
        UUID previousOwner = UUID.randomUUID();
        UUID newOwner = UUID.randomUUID();
        String token = "fcm-token-" + UUID.randomUUID();
        String building = "[\"" + BUILDING_A + "\"]";
        publish(withDevices(previousOwner, building, device(token, "WEB", "2026-11-29T05:00:00Z"),
                "2026-11-29T05:00:01Z"));
        awaitUntil(() -> ownerOf(token) != null);
        assertThat(ownerOf(token)).isEqualTo(previousOwner);

        // The phone changed account: the new owner is published with a newer updatedAt...
        publish(withDevices(newOwner, building, device(token, "ANDROID", "2026-11-29T06:00:00Z"),
                "2026-11-29T06:00:01Z"));
        awaitUntil(() -> newOwner.equals(ownerOf(token)));
        // ...and a late event of the previous owner that still lists the token does not take it back.
        UUID lateEvent = UUID.randomUUID();
        publish(withDevices(lateEvent, previousOwner, building, device(token, "WEB", "2026-11-29T05:00:00Z"),
                "2026-11-29T06:30:00Z"));
        awaitUntil(() -> output.getOut().contains("(event " + lateEvent + ")"));

        assertThat(ownerOf(token)).isEqualTo(newOwner);
        assertThat(jdbcTemplate.queryForObject("SELECT platform FROM alert_devices WHERE token = ?", String.class,
                token)).isEqualTo("ANDROID");
        assertThat(output.getAll()).as("the token never reaches the log").doesNotContain(token);
    }

    @Test
    void keepsTheAlertPhoneOfTheUserWithoutLoggingIt(CapturedOutput output) {
        UUID userId = UUID.randomUUID();
        String phone = "+51987654321";
        publish("{\"eventId\":\"" + UUID.randomUUID() + "\",\"userId\":\"" + userId + "\",\"buildingIds\":[\""
                + BUILDING_A + "\"],\"email\":\"" + EMAIL + "\",\"phone\":\"" + phone
                + "\",\"devices\":[],\"occurredAt\":\"2026-11-29T06:00:00Z\"}");

        awaitUntil(() -> recipientsOf(userId) == 1);
        assertThat(jdbcTemplate.queryForObject("SELECT phone FROM alert_recipients WHERE user_id = ?", String.class,
                userId)).isEqualTo(phone);
        assertThat(output.getAll()).as("the phone never reaches the log").doesNotContain(phone);
    }

    @Test
    void aLaterEventWithoutBuildingsDeletesTheRecipients() {
        UUID userId = UUID.randomUUID();
        publish(event(UUID.randomUUID(), userId, "[\"" + BUILDING_A + "\"]", "\"" + EMAIL + "\"",
                "2026-11-28T06:00:00Z"));
        awaitUntil(() -> recipientsOf(userId) == 1);

        publish(event(UUID.randomUUID(), userId, "[]", "null", "2026-11-28T07:00:00Z"));

        awaitUntil(() -> recipientsOf(userId) == 0);
    }

    @Test
    void aMalformedEventGoesToTheDeadLetterQueue(CapturedOutput output) {
        UUID userId = UUID.randomUUID();

        // No email although the user has a building.
        publish(event(UUID.randomUUID(), userId, "[\"" + BUILDING_A + "\"]", "null", "2026-11-28T06:00:00Z"));
        publish("{\"eventId\":\"not-a-uuid\",\"email\":\"" + EMAIL + "\"}");

        assertThat(rabbitTemplate.receive(AlertContactMessagingConfiguration.ALERT_CONTACT_CHANGED_DLQ, 10_000))
                .isNotNull();
        assertThat(rabbitTemplate.receive(AlertContactMessagingConfiguration.ALERT_CONTACT_CHANGED_DLQ, 10_000))
                .isNotNull();
        assertThat(recipientsOf(userId)).isZero();
        assertThat(output.getAll()).doesNotContain(EMAIL);
    }

    @Test
    void theDeadLetterQueueKeepsMessagesAtMostSevenDays() throws Exception {
        String queues = RABBIT.execInContainer("rabbitmqctl", "-q", "list_queues", "name", "arguments").getStdout();

        assertThat(queues.lines().filter(line -> line.startsWith(
                AlertContactMessagingConfiguration.ALERT_CONTACT_CHANGED_DLQ + "\t")))
                .singleElement().asString().contains("x-message-ttl").contains("604800000");
    }

    private void publish(String json) {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        rabbitTemplate.send(AlertContactMessagingConfiguration.IAM_EXCHANGE,
                AlertContactMessagingConfiguration.ALERT_CONTACT_CHANGED_ROUTING_KEY,
                new Message(json.getBytes(StandardCharsets.UTF_8), properties));
    }

    private static String event(UUID eventId, UUID userId, String buildingIds, String email, String occurredAt) {
        return "{\"eventId\":\"" + eventId + "\",\"userId\":\"" + userId + "\",\"buildingIds\":" + buildingIds
                + ",\"email\":" + email + ",\"occurredAt\":\"" + occurredAt + "\"}";
    }

    private static String withDevices(UUID userId, String buildingIds, String devices, String occurredAt) {
        return withDevices(UUID.randomUUID(), userId, buildingIds, devices, occurredAt);
    }

    private static String withDevices(UUID eventId, UUID userId, String buildingIds, String devices,
                                      String occurredAt) {
        return "{\"eventId\":\"" + eventId + "\",\"userId\":\"" + userId + "\",\"buildingIds\":" + buildingIds
                + ",\"email\":\"" + EMAIL + "\",\"devices\":[" + devices + "],\"occurredAt\":\"" + occurredAt
                + "\"}";
    }

    private static String device(String token, String platform, String updatedAt) {
        return "{\"token\":\"" + token + "\",\"platform\":\"" + platform + "\",\"updatedAt\":\"" + updatedAt
                + "\"}";
    }

    private UUID ownerOf(String token) {
        return jdbcTemplate.query("SELECT user_id FROM alert_devices WHERE token = ?",
                rows -> rows.next() ? rows.getObject(1, UUID.class) : null, token);
    }

    private int recipientsOf(UUID userId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM alert_recipients WHERE user_id = ?", Integer.class, userId);
        return count == null ? 0 : count;
    }

    private static void awaitUntil(BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Condition not met within 15 seconds");
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
