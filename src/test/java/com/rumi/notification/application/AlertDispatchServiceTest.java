package com.rumi.notification.application;

import com.rumi.notification.AlertFixtures;
import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertDispatch;
import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.model.AlertSeverity;
import com.rumi.notification.domain.model.DispatchChannel;
import com.rumi.notification.domain.model.DispatchStatus;
import com.rumi.notification.domain.service.EmailMessage;
import com.rumi.notification.domain.service.EmailSendException;
import com.rumi.notification.domain.service.EmailSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

class AlertDispatchServiceTest {

    private static final UUID USER_ID = UUID.fromString("d4e5f6a7-b8c9-4d0e-9f1a-2b3c4d5e6f70");

    private final InMemoryAlertRepository alerts = new InMemoryAlertRepository();
    private final InMemoryAlertRecipientRepository recipients = new InMemoryAlertRecipientRepository();
    private final InMemoryAlertDispatchRepository dispatches = new InMemoryAlertDispatchRepository();
    private final ScriptedSender sender = new ScriptedSender();
    private final MovableClock clock = new MovableClock(AlertFixtures.NOW);
    private final AlertDispatchService service = new AlertDispatchService(dispatches, alerts, recipients,
            new InMemoryAlertDeviceRepository(),
            (alert, recipient, key) -> new EmailMessage(recipient.email(), "[Rumi] " + alert.getTitle(),
                    "<p>" + alert.getMessage() + "</p>", alert.getMessage(), key),
            sender, (alert, device, key, ttl) -> {
                throw new AssertionError("no push in the email tests");
            }, message -> {
                throw new AssertionError("no push in the email tests");
            }, AlertChannelPolicies.DEFAULT, AlertChannelPolicies.PUSH, clock);

    private Alert alert;
    private AlertDispatch dispatch;

    @BeforeEach
    void anAlertWithOnePendingEmail() {
        alert = alerts.save(AlertFixtures.seismicAlert(AlertSeverity.CRITICAL));
        recipients.replaceForUser(USER_ID,
                List.of(new AlertRecipient(USER_ID, alert.getBuildingId(), "luis.quispe@rumi.pe")),
                UUID.randomUUID(), AlertFixtures.NOW);
        dispatch = AlertDispatch.pendingEmail(UUID.randomUUID(), alert, USER_ID, AlertFixtures.NOW);
        dispatches.addAll(List.of(dispatch));
    }

    @Test
    void sendsTheEmailToTheCurrentAddressWithTheKeyOfTheAlertAndTheUser() {
        assertThat(service.dispatchBatch(DispatchChannel.EMAIL, 20)).isEqualTo(1);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.SENT);
        assertThat(dispatch.getSentAt()).isEqualTo(AlertFixtures.NOW);
        assertThat(dispatch.getProviderMessageId()).isEqualTo("provider-1");
        assertThat(dispatch.getAttempts()).isEqualTo(1);
        assertThat(sender.sent).singleElement().satisfies(message -> {
            assertThat(message.to()).isEqualTo("luis.quispe@rumi.pe");
            assertThat(message.idempotencyKey()).isEqualTo("alert:" + alert.getId() + ":" + USER_ID);
        });

        assertThat(service.dispatchBatch(DispatchChannel.EMAIL, 20)).as("a sent dispatch is never picked again").isZero();
        assertThat(sender.sent).hasSize(1);
    }

    @Test
    void aTransientFailureIsRetriedWithBackoffUntilItWorks() {
        sender.failNext(EmailSendException.Outcome.TRANSIENT);
        sender.failNext(EmailSendException.Outcome.TRANSIENT);

        service.dispatchBatch(DispatchChannel.EMAIL, 20);
        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.PENDING);
        assertThat(dispatch.getNextAttemptAt()).isEqualTo(AlertFixtures.NOW.plusSeconds(5));

        service.dispatchBatch(DispatchChannel.EMAIL, 20);
        assertThat(sender.calls).as("not due yet").isEqualTo(1);

        clock.advance(Duration.ofSeconds(5));
        service.dispatchBatch(DispatchChannel.EMAIL, 20);
        assertThat(dispatch.getNextAttemptAt()).as("the wait doubles").isEqualTo(clock.instant().plusSeconds(10));

        clock.advance(Duration.ofSeconds(10));
        assertThat(service.dispatchBatch(DispatchChannel.EMAIL, 20)).isEqualTo(1);
        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.SENT);
        assertThat(dispatch.getAttempts()).isEqualTo(3);
        assertThat(dispatch.getLastError()).isNull();
    }

    @Test
    void afterTheMaximumAttemptsTheDispatchFails() {
        for (int attempt = 0; attempt < 5; attempt++) {
            sender.failNext(EmailSendException.Outcome.TRANSIENT);
        }

        for (int attempt = 0; attempt < 5; attempt++) {
            service.dispatchBatch(DispatchChannel.EMAIL, 20);
            clock.advance(Duration.ofMinutes(5));
        }

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.FAILED);
        assertThat(dispatch.getAttempts()).isEqualTo(5);
        assertThat(dispatch.getLastError()).startsWith("TRANSIENT");
    }

    @Test
    void aPermanentFailureIsNotRetried() {
        sender.failNext(EmailSendException.Outcome.PERMANENT);

        service.dispatchBatch(DispatchChannel.EMAIL, 20);
        clock.advance(Duration.ofMinutes(10));
        service.dispatchBatch(DispatchChannel.EMAIL, 20);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.FAILED);
        assertThat(sender.calls).isEqualTo(1);
    }

    @Test
    void anUnknownOutcomeIsNotRetriedSoTheEmailNeverGoesTwice() {
        sender.failNext(EmailSendException.Outcome.UNKNOWN);

        service.dispatchBatch(DispatchChannel.EMAIL, 20);
        clock.advance(Duration.ofMinutes(10));
        service.dispatchBatch(DispatchChannel.EMAIL, 20);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.UNKNOWN);
        assertThat(sender.calls).isEqualTo(1);
    }

    @Test
    void aUserWhoLeftTheBuildingIsSkipped() {
        recipients.replaceForUser(USER_ID, List.of(), UUID.randomUUID(), AlertFixtures.NOW.plusSeconds(1));

        service.dispatchBatch(DispatchChannel.EMAIL, 20);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.SKIPPED);
        assertThat(dispatch.getLastError()).isEqualTo("The user no longer gets the alerts of the building");
        assertThat(sender.calls).isZero();
    }

    @Test
    void anEmailStillPendingAnHourAfterTheAlertIsSkipped() {
        sender.failNext(EmailSendException.Outcome.TRANSIENT);
        service.dispatchBatch(DispatchChannel.EMAIL, 20);

        clock.advance(Duration.ofHours(1).plusSeconds(1));
        service.dispatchBatch(DispatchChannel.EMAIL, 20);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.SKIPPED);
        assertThat(dispatch.getLastError()).startsWith("Expired");
        assertThat(sender.calls).isEqualTo(1);
    }

    @Test
    void anUnexpectedErrorFailsOnlyThatDispatch() {
        sender.throwNext(() -> new IllegalStateException("bug"));
        UUID otherUser = UUID.randomUUID();
        recipients.replaceForUser(otherUser,
                List.of(new AlertRecipient(otherUser, alert.getBuildingId(), "ana@rumi.pe")),
                UUID.randomUUID(), AlertFixtures.NOW);
        AlertDispatch other = AlertDispatch.pendingEmail(UUID.randomUUID(), alert, otherUser,
                AlertFixtures.NOW.plusSeconds(1));
        dispatches.addAll(List.of(other));
        clock.advance(Duration.ofSeconds(1));

        assertThat(service.dispatchBatch(DispatchChannel.EMAIL, 20)).isEqualTo(1);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.FAILED);
        assertThat(dispatch.getLastError()).isEqualTo("Unexpected IllegalStateException while sending the email");
        assertThat(other.getStatus()).isEqualTo(DispatchStatus.SENT);
    }

    @Test
    void theBatchSizeLimitsTheEmailsOfOneRun() {
        for (int index = 0; index < 4; index++) {
            UUID user = UUID.randomUUID();
            recipients.replaceForUser(user, List.of(new AlertRecipient(user, alert.getBuildingId(), "r@rumi.pe")),
                    UUID.randomUUID(), AlertFixtures.NOW);
            dispatches.addAll(List.of(
                    AlertDispatch.pendingEmail(UUID.randomUUID(), alert, user, AlertFixtures.NOW)));
        }

        assertThat(service.dispatchBatch(DispatchChannel.EMAIL, 2)).isEqualTo(2);
        assertThat(service.dispatchBatch(DispatchChannel.EMAIL, 2)).isEqualTo(2);
        assertThat(service.dispatchBatch(DispatchChannel.EMAIL, 2)).isEqualTo(1);
    }

    /** Answers with the scripted failures first, then succeeds. */
    private static final class ScriptedSender implements EmailSender {

        private final Deque<Supplier<RuntimeException>> failures = new ArrayDeque<>();
        final List<EmailMessage> sent = new ArrayList<>();
        int calls;

        void failNext(EmailSendException.Outcome outcome) {
            failures.add(() -> new EmailSendException(outcome, "provider said no", null));
        }

        void throwNext(Supplier<RuntimeException> failure) {
            failures.add(failure);
        }

        @Override
        public String send(EmailMessage message) {
            calls++;
            Supplier<RuntimeException> failure = failures.poll();
            if (failure != null) {
                throw failure.get();
            }
            sent.add(message);
            return "provider-" + sent.size();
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
