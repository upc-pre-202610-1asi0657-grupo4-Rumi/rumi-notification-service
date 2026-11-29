package com.rumi.notification.infrastructure.email;

import com.icegreen.greenmail.configuration.GreenMailConfiguration;
import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.ServerSetup;
import com.rumi.notification.domain.service.PushGatewayClient;
import com.rumi.notification.infrastructure.messaging.rabbitmq.AlertContactMessagingConfiguration;
import com.rumi.notification.infrastructure.push.FakePushGatewayClient;
import com.rumi.notification.infrastructure.messaging.rabbitmq.NotificationMessagingConfiguration;
import jakarta.mail.BodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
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

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The whole path on real infrastructure: IAM contacts and a Seismic risk event arrive by RabbitMQ, the alert plans
 * its dispatches in PostgreSQL (tables of docs/schema.sql) and the scheduled dispatcher emails the members of the
 * building through SMTP (GreenMail in process). No address reaches the logs of Rumi.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "rumi.email.provider=smtp",
        "rumi.alerts.dispatch.interval=PT0.2S"
})
@ExtendWith(OutputCaptureExtension.class)
class AlertEmailIntegrationTest {

    static final int SMTP_PORT = freePort();
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("notificationsdb");
    private static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3.13-management");
    private static final String RESIDENT_EMAIL = "luis.quispe@rumi.pe";
    private static final String ADMINISTRATOR_EMAIL = "ana.torres@rumi.pe";
    private static final String NEIGHBOR_EMAIL = "otro.vecino@rumi.pe";
    private static final String DEVICE_TOKEN = "fcm-token-of-the-resident-browser-QWE456";

    static {
        POSTGRES.start();
        RABBIT.start();
    }

    @RegisterExtension
    static final GreenMailExtension SMTP = new GreenMailExtension(new ServerSetup(SMTP_PORT, "127.0.0.1", "smtp"))
            .withConfiguration(GreenMailConfiguration.aConfig().withDisabledAuthentication());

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
        registry.add("rumi.email.smtp.host", () -> "127.0.0.1");
        registry.add("rumi.email.smtp.port", () -> SMTP_PORT);
    }

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PushGatewayClient pushClient;

    @Test
    void aCriticalAlertIsPushedAndEmailedOnceToEachMemberOfTheBuildingAndToNobodyElse(CapturedOutput output)
            throws Exception {
        UUID building = UUID.randomUUID();
        UUID otherBuilding = UUID.randomUUID();
        UUID resident = UUID.randomUUID();
        UUID administrator = UUID.randomUUID();
        contact(resident, building, RESIDENT_EMAIL, DEVICE_TOKEN);
        contact(administrator, building, ADMINISTRATOR_EMAIL);
        contact(UUID.randomUUID(), otherBuilding, NEIGHBOR_EMAIL);
        awaitUntil(() -> count("SELECT count(*) FROM alert_recipients") >= 3
                && count("SELECT count(*) FROM alert_devices") == 1);

        String risk = risk(building, UUID.randomUUID(), "CRITICAL");
        publishRisk(risk);

        assertThat(SMTP.waitForIncomingEmail(15_000, 2)).isTrue();
        MimeMessage[] received = SMTP.getReceivedMessages();
        assertThat(Arrays.stream(received).map(AlertEmailIntegrationTest::recipient))
                .containsExactlyInAnyOrder(RESIDENT_EMAIL, ADMINISTRATOR_EMAIL);
        MimeMessage email = received[0];
        assertThat(email.getSubject()).isEqualTo("[Rumi] Alerta CRÍTICA: Anomalía estructural crítica tras un sismo");
        String text = plainText((MimeMultipart) email.getContent());
        assertThat(text)
                .contains("ALERTA CRÍTICA · TU EDIFICIO")
                .contains("Rumi complementa al SASPe; no es una alerta oficial.")
                .contains("Tu correo se usa solo para enviarte")
                .containsPattern("Ver la alerta en Rumi: http://localhost:4200/alerts/[0-9a-f-]{36}")
                .doesNotContain(RESIDENT_EMAIL);
        awaitUntil(() -> count("SELECT count(*) FROM alert_dispatches WHERE status = 'SENT'") == 3);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM alert_dispatches WHERE sent_at IS NOT NULL AND provider_message_id IS NOT NULL",
                Integer.class)).isEqualTo(3);
        // One push, to the only device of the building (the fake provider of the tests).
        assertThat(count("SELECT count(*) FROM alert_dispatches WHERE channel = 'PUSH' AND device_id IS NOT NULL"))
                .isEqualTo(1);
        assertThat(((FakePushGatewayClient) pushClient).sent()).singleElement().satisfies(push -> {
            assertThat(push.token()).isEqualTo(DEVICE_TOKEN);
            assertThat(push.title()).isEqualTo("Rumi · Alerta CRÍTICA");
        });

        // The same risk event again (a redelivery) and a MEDIUM alert: no new email.
        publishRisk(risk);
        publishRisk(risk(building, UUID.randomUUID(), "MEDIUM"));
        awaitUntil(() -> count("SELECT count(*) FROM alerts") == 2);
        Thread.sleep(1_500);
        assertThat(SMTP.getReceivedMessages()).hasSize(2);
        assertThat(count("SELECT count(*) FROM alert_dispatches")).isEqualTo(3);
        assertThat(((FakePushGatewayClient) pushClient).sent()).hasSize(1);

        // GreenMail (the test SMTP server, not Rumi) logs the mailboxes it creates; Rumi's own lines must not.
        assertThat(output.getAll().lines().filter(line -> !line.contains("c.icegreen.greenmail")))
                .noneMatch(line -> line.contains(RESIDENT_EMAIL) || line.contains(ADMINISTRATOR_EMAIL)
                        || line.contains(NEIGHBOR_EMAIL) || line.contains(DEVICE_TOKEN));
        assertThat(output.getAll()).contains("l***@rumi.pe");
    }

    private void contact(UUID userId, UUID buildingId, String email) {
        contact(userId, buildingId, email, null);
    }

    private void contact(UUID userId, UUID buildingId, String email, String deviceToken) {
        String devices = deviceToken == null ? "[]" : "[{\"token\":\"" + deviceToken
                + "\",\"platform\":\"WEB\",\"updatedAt\":\"" + Instant.now() + "\"}]";
        String json = "{\"eventId\":\"" + UUID.randomUUID() + "\",\"userId\":\"" + userId + "\",\"buildingIds\":[\""
                + buildingId + "\"],\"email\":\"" + email + "\",\"devices\":" + devices + ",\"occurredAt\":\""
                + Instant.now() + "\"}";
        publish(AlertContactMessagingConfiguration.IAM_EXCHANGE,
                AlertContactMessagingConfiguration.ALERT_CONTACT_CHANGED_ROUTING_KEY, json);
    }

    private void publishRisk(String json) {
        publish(NotificationMessagingConfiguration.EXCHANGE, NotificationMessagingConfiguration.ROUTING_KEY, json);
    }

    /** The JSON that Seismic Correlation publishes (CorrelatedSeismicEventCreated). */
    private static String risk(UUID buildingId, UUID riskIndexId, String level) {
        return "{\"buildingId\":\"" + buildingId + "\",\"riskIndexId\":\"" + riskIndexId
                + "\",\"seismicEventId\":\"" + UUID.randomUUID() + "\",\"riskLevel\":\"" + level
                + "\",\"calculatedAt\":\"" + Instant.now() + "\"}";
    }

    private void publish(String exchange, String routingKey, String json) {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        rabbitTemplate.send(exchange, routingKey, new Message(json.getBytes(StandardCharsets.UTF_8), properties));
    }

    private int count(String sql) {
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class);
        return count == null ? 0 : count;
    }

    private static String recipient(MimeMessage message) {
        try {
            return message.getAllRecipients()[0].toString();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static String plainText(MimeMultipart parts) throws Exception {
        for (int index = 0; index < parts.getCount(); index++) {
            BodyPart part = parts.getBodyPart(index);
            if (part.isMimeType("text/plain")) {
                return (String) part.getContent();
            }
            if (part.getContent() instanceof MimeMultipart nested) {
                String text = plainText(nested);
                if (text != null) {
                    return text;
                }
            }
        }
        return null;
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

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
