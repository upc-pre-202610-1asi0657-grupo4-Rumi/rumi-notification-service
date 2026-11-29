package com.rumi.notification.application;

import com.rumi.notification.AlertFixtures;
import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertDispatch;
import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.model.AlertSeverity;
import com.rumi.notification.domain.model.DispatchStatus;
import com.rumi.notification.domain.service.SmsMessage;
import com.rumi.notification.domain.service.SmsSendException;
import com.rumi.notification.domain.service.SmsSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class AlertSmsDispatchTest {

    private static final UUID USER_ID = UUID.fromString("d4e5f6a7-b8c9-4d0e-9f1a-2b3c4d5e6f70");
    private static final String MOBILE = "+51987654321";

    private final InMemoryAlertRepository alerts = new InMemoryAlertRepository();
    private final InMemoryAlertRecipientRepository recipients = new InMemoryAlertRecipientRepository();
    private final InMemoryAlertDispatchRepository dispatches = new InMemoryAlertDispatchRepository();
    private final ScriptedSmsSender sender = new ScriptedSmsSender();
    private final MovableClock clock = new MovableClock(AlertFixtures.NOW);

    private Alert alert;
    private AlertDispatch dispatch;

    @BeforeEach
    void aCriticalAlertWithOnePendingSms() {
        alert = alerts.save(AlertFixtures.seismicAlert(AlertSeverity.CRITICAL));
        recipients.replaceForUser(USER_ID, List.of(new AlertRecipient(USER_ID, alert.getBuildingId(), "l@rumi.pe",
                MOBILE)), UUID.randomUUID(), AlertFixtures.NOW);
        dispatch = AlertDispatch.pendingSms(UUID.randomUUID(), alert, USER_ID, AlertFixtures.NOW);
        dispatches.addAll(List.of(dispatch));
    }

    @Test
    void sendsTheSmsAndKeepsTheMessageIdOfTheProviderWithoutLoggingTheNumber(CapturedOutput output) {
        clock.advance(Duration.ofMinutes(10));

        assertThat(service(200).dispatchBatch(20)).isEqualTo(1);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.SENT);
        assertThat(dispatch.getProviderMessageId()).isEqualTo("msg-1");
        assertThat(dispatch.getSentAt()).isEqualTo(AlertFixtures.NOW.plus(Duration.ofMinutes(10)));
        assertThat(sender.sent).singleElement().satisfies(message -> {
            assertThat(message.to()).isEqualTo(MOBILE);
            assertThat(message.idempotencyKey()).isEqualTo("alert:" + alert.getId() + ":" + USER_ID + ":sms");
            assertThat(message.timeToLive()).as("until the alert expires").isEqualTo(Duration.ofMinutes(50));
        });
        assertThat(output.getAll()).contains("+51******321").doesNotContain(MOBILE);
    }

    @Test
    void anSmsStillPendingOneHourAfterTheAlertIsSkipped() {
        clock.advance(Duration.ofMinutes(61));

        service(200).dispatchBatch(20);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.SKIPPED);
        assertThat(dispatch.getLastError()).startsWith("Expired");
        assertThat(sender.sent).isEmpty();
    }

    @Test
    void aUserThatWithdrewItsConsentOrLeftTheBuildingGetsNoSms() {
        recipients.replaceForUser(USER_ID, List.of(new AlertRecipient(USER_ID, alert.getBuildingId(), "l@rumi.pe")),
                UUID.randomUUID(), AlertFixtures.NOW.plusSeconds(1));

        service(200).dispatchBatch(20);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.SKIPPED);
        assertThat(sender.sent).isEmpty();
    }

    @Test
    void aTransientFailureIsRetriedWithBackoffAndThenSent() {
        sender.failNext(SmsSendException.Outcome.TRANSIENT);

        service(200).dispatchBatch(20);
        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.PENDING);
        assertThat(dispatch.getAttempts()).isEqualTo(1);
        assertThat(dispatch.getNextAttemptAt()).isEqualTo(AlertFixtures.NOW.plusSeconds(5));

        clock.advance(Duration.ofSeconds(5));
        service(200).dispatchBatch(20);
        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.SENT);
    }

    @Test
    void aPermanentFailureIsFailedAndAnUnknownOneIsNeverRetried() {
        sender.failNext(SmsSendException.Outcome.PERMANENT);
        service(200).dispatchBatch(20);
        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.FAILED);
        assertThat(dispatch.getLastError())
                .isEqualTo("PERMANENT: ConflictException:DESTINATION_PHONE_NUMBER_NOT_VERIFIED");

        AlertDispatch another = AlertDispatch.pendingSms(UUID.randomUUID(), alerts.save(
                AlertFixtures.seismicAlert(AlertSeverity.CRITICAL)), USER_ID, AlertFixtures.NOW);
        dispatches.addAll(List.of(another));
        sender.failNext(SmsSendException.Outcome.UNKNOWN);
        service(200).dispatchBatch(20);
        clock.advance(Duration.ofMinutes(5));
        service(200).dispatchBatch(20);

        assertThat(another.getStatus()).isEqualTo(DispatchStatus.UNKNOWN);
        assertThat(another.getAttempts()).isEqualTo(1);
    }

    @Test
    void pastTheCapPerHourTheDueSmsAreSkippedWithOneWarning(CapturedOutput output) {
        dispatches.smsSentEarlier = 1;
        AlertDispatch second = AlertDispatch.pendingSms(UUID.randomUUID(), alerts.save(
                AlertFixtures.seismicAlert(AlertSeverity.CRITICAL)), USER_ID, AlertFixtures.NOW.plusSeconds(1));
        AlertDispatch third = AlertDispatch.pendingSms(UUID.randomUUID(), alerts.save(
                AlertFixtures.seismicAlert(AlertSeverity.CRITICAL)), USER_ID, AlertFixtures.NOW.plusSeconds(2));
        dispatches.addAll(List.of(second, third));
        clock.advance(Duration.ofSeconds(3));

        assertThat(service(2).dispatchBatch(20)).isEqualTo(1);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.SENT);
        assertThat(List.of(second, third)).allSatisfy(skipped -> {
            assertThat(skipped.getStatus()).isEqualTo(DispatchStatus.SKIPPED);
            assertThat(skipped.getLastError()).startsWith("SMS_HOURLY_CAP");
        });
        assertThat(output.getOut().split("SMS were sent in the last hour", -1)).hasSize(2);
    }

    @Test
    void theSmsOfTheLastHourCountAcrossBatches() {
        dispatches.smsSentEarlier = 200;

        service(200).dispatchBatch(20);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.SKIPPED);
        assertThat(sender.sent).isEmpty();
    }

    @Test
    void aBugWhileWritingTheSmsFailsOnlyThatDispatch() {
        AlertSmsDispatchService broken = new AlertSmsDispatchService(dispatches, alerts, recipients,
                (anAlert, phone, key, ttl) -> {
                    throw new IllegalStateException("template");
                }, sender, AlertChannelPolicies.SMS, new SmsCaps(50, 200), clock);

        broken.dispatchBatch(20);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.FAILED);
        assertThat(dispatch.getLastError()).isEqualTo("Unexpected IllegalStateException while writing the SMS");
    }

    private AlertSmsDispatchService service(int maxPerHour) {
        return new AlertSmsDispatchService(dispatches, alerts, recipients,
                (anAlert, phone, key, ttl) -> new SmsMessage(phone, "RUMI ALERTA CRITICA", ttl, key), sender,
                AlertChannelPolicies.SMS, new SmsCaps(50, maxPerHour), clock);
    }

    private static final class ScriptedSmsSender implements SmsSender {

        private final List<SmsMessage> sent = new ArrayList<>();
        private final Deque<SmsSendException.Outcome> failures = new ArrayDeque<>();

        void failNext(SmsSendException.Outcome outcome) {
            failures.add(outcome);
        }

        @Override
        public String send(SmsMessage message) {
            SmsSendException.Outcome failure = failures.poll();
            if (failure != null) {
                throw new SmsSendException(failure, failure == SmsSendException.Outcome.PERMANENT
                        ? "ConflictException:DESTINATION_PHONE_NUMBER_NOT_VERIFIED" : "provider failure", null);
            }
            sent.add(message);
            return "msg-" + sent.size();
        }
    }

    private static final class MovableClock extends Clock {

        private Instant now;

        MovableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
