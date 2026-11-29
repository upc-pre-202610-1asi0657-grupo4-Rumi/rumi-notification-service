package com.rumi.notification.infrastructure.persistence;

import com.rumi.notification.AlertFixtures;
import com.rumi.notification.application.AlertDispatchService;
import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertDispatch;
import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.model.AlertSeverity;
import com.rumi.notification.domain.model.DispatchChannel;
import com.rumi.notification.domain.repository.AlertDispatchRepository;
import com.rumi.notification.domain.repository.AlertRecipientRepository;
import com.rumi.notification.domain.repository.AlertRepository;
import com.rumi.notification.domain.service.EmailMessage;
import com.rumi.notification.domain.service.EmailSender;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Two dispatchers at once on a real PostgreSQL (FOR UPDATE SKIP LOCKED): each email is sent once. The scheduler
 * and the listeners are off; the test calls the dispatcher itself, with a slow stand-in for the provider.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "rumi.alerts.dispatch.enabled=false",
        "rumi.alerts.dispatch.push.enabled=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
class AlertDispatchLockingIntegrationTest {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("notificationsdb");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.sql.init.mode", () -> "always");
        registry.add("spring.sql.init.schema-locations", () -> "file:docs/schema.sql");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    @TestConfiguration
    static class SlowProvider {

        @Bean
        @Primary
        RecordingSender recordingSender() {
            return new RecordingSender();
        }
    }

    @Autowired
    private AlertDispatchService dispatchService;

    @Autowired
    private AlertRepository alerts;

    @Autowired
    private AlertRecipientRepository recipients;

    @Autowired
    private AlertDispatchRepository dispatches;

    @Autowired
    private RecordingSender sender;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void twoDispatchersRunningAtTheSameTimeNeverSendTheSameEmail() throws Exception {
        Instant now = Instant.now();
        Alert alert = alerts.save(AlertFixtures.seismicAlert(UUID.randomUUID(), AlertSeverity.CRITICAL, now));
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> IntStream.range(0, 10)
                .forEach(index -> {
                    UUID user = UUID.randomUUID();
                    recipients.replaceForUser(user, List.of(new AlertRecipient(user, alert.getBuildingId(),
                            "vecino" + index + "@rumi.pe")), UUID.randomUUID(), now);
                    dispatches.addAll(List.of(
                            AlertDispatch.pendingEmail(UUID.randomUUID(), alert, user, now)));
                }));

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = executor.submit(() -> dispatchService.dispatchBatch(DispatchChannel.EMAIL, 5));
            Future<Integer> second = executor.submit(() -> dispatchService.dispatchBatch(DispatchChannel.EMAIL, 5));
            assertThat(first.get(30, TimeUnit.SECONDS) + second.get(30, TimeUnit.SECONDS)).isEqualTo(10);
        } finally {
            executor.shutdownNow();
        }

        assertThat(sender.keys).hasSize(10).doesNotHaveDuplicates();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM alert_dispatches WHERE alert_id = ? AND status = 'SENT'", Integer.class,
                alert.getId())).isEqualTo(10);
    }

    /** Takes 100 ms per email, so both dispatchers are sending at the same time. */
    static class RecordingSender implements EmailSender {

        final List<String> keys = new CopyOnWriteArrayList<>();

        @Override
        public String send(EmailMessage message) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            keys.add(message.idempotencyKey());
            return "id-" + keys.size();
        }
    }
}
