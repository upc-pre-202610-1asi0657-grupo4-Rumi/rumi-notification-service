package com.rumi.notification.application;

import com.rumi.notification.AlertFixtures;
import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertDispatch;
import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.model.AlertSeverity;
import com.rumi.notification.domain.model.DispatchChannel;
import com.rumi.notification.domain.model.DispatchStatus;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AlertSmsPlanningTest {

    private static final UUID FIRST = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID SECOND = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID THIRD = UUID.fromString("00000000-0000-4000-8000-000000000003");
    private static final UUID WITHOUT_PHONE = UUID.fromString("00000000-0000-4000-8000-000000000004");

    private final InMemoryAlertRecipientRepository recipients = new InMemoryAlertRecipientRepository();
    private final InMemoryAlertDispatchRepository dispatches = new InMemoryAlertDispatchRepository();

    @Test
    void aCriticalAlertGetsOneSmsPerMemberWithAPhone() {
        members();
        Alert alert = AlertFixtures.seismicAlert(AlertSeverity.CRITICAL);

        planner(50).plan(alert);

        assertThat(sms()).extracting(AlertDispatch::getUserId).containsExactlyInAnyOrder(FIRST, SECOND, THIRD);
        assertThat(sms()).allSatisfy(dispatch -> {
            assertThat(dispatch.getStatus()).isEqualTo(DispatchStatus.PENDING);
            assertThat(dispatch.getDeviceId()).isNull();
            assertThat(dispatch.idempotencyKey()).endsWith(":sms");
        });
        assertThat(dispatches.dispatches).filteredOn(dispatch -> dispatch.getChannel() == DispatchChannel.EMAIL)
                .hasSize(4);
    }

    @Test
    void aHighAlertGetsNoSms() {
        members();

        planner(50).plan(AlertFixtures.seismicAlert(AlertSeverity.HIGH));

        assertThat(sms()).isEmpty();
        assertThat(dispatches.dispatches).isNotEmpty();
    }

    @Test
    void pastTheCapPerAlertTheOtherMembersGetASkippedSmsInAStableOrder() {
        members();

        planner(1).plan(AlertFixtures.seismicAlert(AlertSeverity.CRITICAL));

        assertThat(sms()).filteredOn(dispatch -> dispatch.getStatus() == DispatchStatus.PENDING)
                .extracting(AlertDispatch::getUserId).containsExactly(FIRST);
        assertThat(sms()).filteredOn(dispatch -> dispatch.getStatus() == DispatchStatus.SKIPPED)
                .extracting(AlertDispatch::getUserId).containsExactlyInAnyOrder(SECOND, THIRD);
        assertThat(sms()).filteredOn(dispatch -> dispatch.getStatus() == DispatchStatus.SKIPPED)
                .allSatisfy(dispatch -> assertThat(dispatch.getLastError()).startsWith("SMS_ALERT_CAP"));
    }

    private void members() {
        for (UUID userId : List.of(THIRD, SECOND, FIRST)) {
            recipients.replaceForUser(userId, List.of(new AlertRecipient(userId, AlertFixtures.BUILDING_ID,
                    "vecino@rumi.pe", "+5198765432" + userId.toString().charAt(35))), UUID.randomUUID(),
                    AlertFixtures.NOW);
        }
        recipients.replaceForUser(WITHOUT_PHONE, List.of(new AlertRecipient(WITHOUT_PHONE, AlertFixtures.BUILDING_ID,
                "sin.telefono@rumi.pe")), UUID.randomUUID(), AlertFixtures.NOW);
    }

    private AlertDispatchPlanner planner(int maxPerAlert) {
        return new AlertDispatchPlanner(recipients, new InMemoryAlertDeviceRepository(), dispatches,
                AlertChannelPolicies.DEFAULT, AlertChannelPolicies.PUSH, AlertChannelPolicies.SMS,
                new SmsCaps(maxPerAlert, 200), Clock.fixed(AlertFixtures.NOW, ZoneOffset.UTC));
    }

    private List<AlertDispatch> sms() {
        return dispatches.dispatches.stream().filter(dispatch -> dispatch.getChannel() == DispatchChannel.SMS)
                .toList();
    }
}
