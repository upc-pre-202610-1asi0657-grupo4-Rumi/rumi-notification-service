package com.rumi.notification.infrastructure.messaging.rabbitmq;

import com.rumi.notification.PostgresTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.RabbitMQContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The latest earthquake (T10b) on a real RabbitMQ and PostgreSQL. Messages are published exactly as
 * rumi-seismic-service does: raw JSON on rumi.seismic-correlation.events, routing key seismic-correlation.event.reported.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.rabbitmq.listener.simple.auto-startup=true"
})
@ActiveProfiles("test")
@Import(PostgresTestContainer.class)
class SeismicEventReportedSubscriberIntegrationTest {

    private static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3.13-management");
    private static final Instant OCCURRED = Instant.parse("2026-11-28T02:55:34Z");

    static {
        RABBIT.start();
    }

    @DynamicPropertySource
    static void rabbitProperties(DynamicPropertyRegistry registry) {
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
        jdbcTemplate.update("DELETE FROM latest_reported_earthquake");
        while (rabbitTemplate.receive(NotificationEventsConfiguration.SEISMIC_EVENT_REPORTED_DLQ) != null) {
            // drain the dead letters of earlier tests
        }
    }

    @Test
    void keepsTheLatestEarthquakeAndIgnoresAnEarlierOneThatArrivesLate() {
        publish(reported("2026-837", 3.4, OCCURRED.plusSeconds(600)));
        awaitValue(this::latest, List.of("2026-837 3.4"));

        publish(reported("2026-836", 4.4, OCCURRED));
        publish(reported("2026-838", 4.5, OCCURRED.plusSeconds(1200)));

        awaitValue(this::latest, List.of("2026-838 4.5"));
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM latest_reported_earthquake", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void anIncompleteOrMalformedMessageGoesToTheDeadLetterQueue() {
        publish("{\"eventId\":\"" + UUID.randomUUID() + "\",\"igpCode\":\"2026-836\"}");
        publish("not json");

        assertThat(rabbitTemplate.receive(NotificationEventsConfiguration.SEISMIC_EVENT_REPORTED_DLQ, 15_000))
                .isNotNull();
        assertThat(rabbitTemplate.receive(NotificationEventsConfiguration.SEISMIC_EVENT_REPORTED_DLQ, 15_000))
                .isNotNull();
        assertThat(latest()).isEmpty();
    }

    private static String reported(String code, double magnitude, Instant occurredAt) {
        return "{\"eventId\":\"" + UUID.randomUUID() + "\",\"igpCode\":\"" + code + "\",\"magnitude\":" + magnitude
                + ",\"reference\":\"108 km al S de Tacna, Tacna - Tacna\",\"latitude\":-18.98,\"longitude\":-70.31,"
                + "\"depthKm\":null,\"occurredAt\":\"" + occurredAt + "\",\"reportedAt\":\""
                + occurredAt.plusSeconds(90) + "\"}";
    }

    private void publish(String json) {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        rabbitTemplate.send(NotificationEventsConfiguration.SEISMIC_EXCHANGE,
                NotificationEventsConfiguration.SEISMIC_EVENT_REPORTED_ROUTING_KEY,
                new Message(json.getBytes(StandardCharsets.UTF_8), properties));
    }

    private List<String> latest() {
        return jdbcTemplate.queryForList("SELECT igp_code || ' ' || magnitude FROM latest_reported_earthquake",
                String.class);
    }

    private static <T> void awaitValue(Supplier<T> actual, T expected) {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (!expected.equals(actual.get())) {
            if (System.nanoTime() > deadline) {
                assertThat(actual.get()).isEqualTo(expected);
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
