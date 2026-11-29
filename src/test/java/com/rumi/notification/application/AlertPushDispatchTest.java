package com.rumi.notification.application;

import com.rumi.notification.AlertFixtures;
import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertDevice;
import com.rumi.notification.domain.model.AlertDispatch;
import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.model.AlertSeverity;
import com.rumi.notification.domain.model.DevicePlatform;
import com.rumi.notification.domain.model.DispatchChannel;
import com.rumi.notification.domain.model.DispatchStatus;
import com.rumi.notification.domain.repository.AlertDeviceRepository;
import com.rumi.notification.domain.service.PushGatewayClient;
import com.rumi.notification.domain.service.PushMessage;
import com.rumi.notification.domain.service.PushSendException;
import com.rumi.notification.domain.service.PushSendException.Outcome;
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
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AlertPushDispatchTest {

    private static final UUID USER_ID = UUID.fromString("d4e5f6a7-b8c9-4d0e-9f1a-2b3c4d5e6f70");
    private static final String TOKEN = "fcm-token-of-the-browser-XYZ789";

    private final InMemoryAlertRepository alerts = new InMemoryAlertRepository();
    private final InMemoryAlertRecipientRepository recipients = new InMemoryAlertRecipientRepository();
    private final InMemoryAlertDeviceRepository devices = new InMemoryAlertDeviceRepository();
    private final InMemoryAlertDispatchRepository dispatches = new InMemoryAlertDispatchRepository();
    private final ScriptedPushClient pushClient = new ScriptedPushClient();
    private final MovableClock clock = new MovableClock(AlertFixtures.NOW);
    private final List<Duration> timesToLive = new ArrayList<>();
    private final AlertDispatchService service = new AlertDispatchService(dispatches, alerts, recipients, devices,
            (alert, recipient, key) -> {
                throw new AssertionError("no email in the push tests");
            }, message -> {
                throw new AssertionError("no email in the push tests");
            }, (alert, device, key, ttl) -> {
                timesToLive.add(ttl);
                return new PushMessage(device.token(), "Rumi · Alerta", alert.getTitle(), Map.of(), null, ttl, key);
            }, pushClient, AlertChannelPolicies.DEFAULT, AlertChannelPolicies.PUSH, clock);

    private Alert alert;
    private AlertDevice device;
    private AlertDispatch dispatch;

    @BeforeEach
    void anAlertWithOnePendingPush() {
        alert = alerts.save(AlertFixtures.seismicAlert(AlertSeverity.CRITICAL));
        recipients.replaceForUser(USER_ID, List.of(new AlertRecipient(USER_ID, alert.getBuildingId(), "l@rumi.pe")),
                UUID.randomUUID(), AlertFixtures.NOW);
        devices.replaceForUser(USER_ID, List.of(
                new AlertDeviceRepository.IncomingDevice(TOKEN, DevicePlatform.WEB, AlertFixtures.NOW)));
        device = devices.findByUserId(USER_ID).getFirst();
        dispatch = AlertDispatch.pendingPush(UUID.randomUUID(), alert, USER_ID, device.id(), AlertFixtures.NOW);
        dispatches.addAll(List.of(dispatch));
    }

    @Test
    void pushesToTheDeviceWithAKeyPerDeviceAndATimeToLiveUntilTheAlertExpires() {
        clock.advance(Duration.ofMinutes(10));

        assertThat(service.dispatchBatch(DispatchChannel.PUSH, 100)).isEqualTo(1);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.SENT);
        assertThat(pushClient.sent).singleElement().satisfies(message -> {
            assertThat(message.token()).isEqualTo(TOKEN);
            assertThat(message.idempotencyKey())
                    .isEqualTo("alert:" + alert.getId() + ":" + USER_ID + ":" + device.id());
        });
        // The alert was raised at NOW: 1 h minus the 10 minutes already gone.
        assertThat(timesToLive).containsExactly(Duration.ofMinutes(50));
    }

    @Test
    void thePushDispatcherNeverPicksEmailsAndTheEmailDispatcherNeverPicksPushes() {
        AlertDispatch email = AlertDispatch.pendingEmail(UUID.randomUUID(), alert, USER_ID, AlertFixtures.NOW);
        dispatches.addAll(List.of(email));

        assertThat(dispatches.lockNextDue(DispatchChannel.EMAIL, AlertFixtures.NOW, 100)).containsExactly(email);
        service.dispatchBatch(DispatchChannel.PUSH, 100);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.SENT);
        assertThat(email.getStatus()).isEqualTo(DispatchStatus.PENDING);
    }

    @Test
    void aRejectedTokenFailsTheDispatchAndTheDeviceIsForgotten() {
        pushClient.failNext(new PushSendException(Outcome.PERMANENT, "FCM 404 UNREGISTERED", true, null));

        service.dispatchBatch(DispatchChannel.PUSH, 100);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.FAILED);
        assertThat(dispatch.getLastError()).isEqualTo("PERMANENT: FCM 404 UNREGISTERED");
        assertThat(devices.devices).isEmpty();
    }

    @Test
    void aPermanentFailureThatIsNotAboutTheTokenKeepsTheDevice() {
        pushClient.failNext(new PushSendException(Outcome.PERMANENT, "FCM 401 THIRD_PARTY_AUTH_ERROR", false, null));

        service.dispatchBatch(DispatchChannel.PUSH, 100);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.FAILED);
        assertThat(devices.devices).hasSize(1);
    }

    @Test
    void theQuotaWaitsAtLeastTheRetryAfterOfTheProvider() {
        pushClient.failNext(new PushSendException(Outcome.TRANSIENT, "FCM 429 QUOTA_EXCEEDED", false,
                Duration.ofSeconds(30)));

        service.dispatchBatch(DispatchChannel.PUSH, 100);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.PENDING);
        // The backoff would be 2 s; FCM asked for 30 s.
        assertThat(dispatch.getNextAttemptAt()).isEqualTo(AlertFixtures.NOW.plusSeconds(30));
        clock.advance(Duration.ofSeconds(30));
        assertThat(service.dispatchBatch(DispatchChannel.PUSH, 100)).isEqualTo(1);
    }

    @Test
    void anUnknownOutcomeIsNotRetried() {
        pushClient.failNext(new PushSendException(Outcome.UNKNOWN, "No answer from FCM within PT5S", false, null));

        service.dispatchBatch(DispatchChannel.PUSH, 100);
        clock.advance(Duration.ofMinutes(5));
        service.dispatchBatch(DispatchChannel.PUSH, 100);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.UNKNOWN);
        assertThat(pushClient.calls).isEqualTo(1);
    }

    @Test
    void aDeviceThatMovedToAnotherUserIsSkipped() {
        devices.replaceForUser(UUID.randomUUID(), List.of(
                new AlertDeviceRepository.IncomingDevice(TOKEN, DevicePlatform.WEB, AlertFixtures.NOW.plusSeconds(5))));

        service.dispatchBatch(DispatchChannel.PUSH, 100);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.SKIPPED);
        assertThat(dispatch.getLastError()).isEqualTo("The device is no longer registered for the user");
        assertThat(pushClient.calls).isZero();
    }

    @Test
    void aPushStillPendingAnHourAfterTheAlertIsSkipped() {
        clock.advance(Duration.ofHours(1).plusSeconds(1));

        service.dispatchBatch(DispatchChannel.PUSH, 100);

        assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.SKIPPED);
        assertThat(pushClient.calls).isZero();
    }

    @Test
    void aPushDispatchNeedsADevice() {
        AlertDispatch withoutDevice = new AlertDispatch(UUID.randomUUID(), alert.getId(), alert.getBuildingId(), USER_ID,
                DispatchChannel.EMAIL, null, DispatchStatus.PENDING, 0, AlertFixtures.NOW, null, null,
                AlertFixtures.NOW, null);

        assertThat(withoutDevice.idempotencyKey()).isEqualTo("alert:" + alert.getId() + ":" + USER_ID);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new AlertDispatch(UUID.randomUUID(), alert.getId(),
                        alert.getBuildingId(), USER_ID, DispatchChannel.PUSH, null, DispatchStatus.PENDING, 0,
                        AlertFixtures.NOW, null, null, AlertFixtures.NOW, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static final class ScriptedPushClient implements PushGatewayClient {

        private final Deque<PushSendException> failures = new ArrayDeque<>();
        final List<PushMessage> sent = new ArrayList<>();
        int calls;

        void failNext(PushSendException failure) {
            failures.add(failure);
        }

        @Override
        public String send(PushMessage message) {
            calls++;
            PushSendException failure = failures.poll();
            if (failure != null) {
                throw failure;
            }
            sent.add(message);
            return "projects/rumi/messages/" + sent.size();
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
