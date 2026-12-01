package com.rumi.notification.application;

import com.rumi.notification.domain.model.AlertDevice;
import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.model.DevicePlatform;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AlertContactApplicationServiceTest {

    private static final UUID USER_ID = UUID.fromString("d4e5f6a7-b8c9-4d0e-9f1a-2b3c4d5e6f70");
    private static final UUID BUILDING_A = UUID.fromString("7a9b3c1d-2e4f-4b6a-8c0d-1e2f3a4b5c6d");
    private static final UUID BUILDING_B = UUID.fromString("1f2e3d4c-5b6a-4978-8695-a4b3c2d1e0f9");
    private static final Instant T1 = Instant.parse("2026-11-28T06:00:00Z");
    private static final Instant T2 = T1.plusSeconds(60);

    private final InMemoryAlertRecipientRepository recipients = new InMemoryAlertRecipientRepository();
    private final InMemoryAlertDeviceRepository devices = new InMemoryAlertDeviceRepository();
    private final AlertContactApplicationService service = new AlertContactApplicationService(recipients, devices);

    @Test
    void keepsOneRecipientPerBuildingOfTheUser() {
        assertThat(service.apply(contact(List.of(BUILDING_A, BUILDING_B), "luis@rumi.pe", T1))).isTrue();

        assertThat(recipients.findByBuildingId(BUILDING_A))
                .containsExactly(new AlertRecipient(USER_ID, BUILDING_A, "luis@rumi.pe"));
        assertThat(recipients.findByBuildingId(BUILDING_B))
                .containsExactly(new AlertRecipient(USER_ID, BUILDING_B, "luis@rumi.pe"));
    }

    @Test
    void keepsTheAlertPhoneWhileTheUserConsentsAndDeletesItWhenAnEventComesWithout() {
        service.apply(new ApplyAlertContactCommand(UUID.randomUUID(), USER_ID, List.of(BUILDING_A), "luis@rumi.pe",
                "+51987654321", null, T1));
        assertThat(recipients.find(USER_ID, BUILDING_A)).hasValueSatisfying(recipient ->
                assertThat(recipient.phone()).isEqualTo("+51987654321"));

        service.apply(contact(List.of(BUILDING_A), "luis@rumi.pe", T2));

        assertThat(recipients.find(USER_ID, BUILDING_A)).hasValueSatisfying(recipient ->
                assertThat(recipient.hasPhone()).isFalse());
    }

    @Test
    void anInvalidPhoneIsRejected() {
        ApplyAlertContactCommand withAnInvalidPhone = new ApplyAlertContactCommand(UUID.randomUUID(), USER_ID,
                List.of(BUILDING_A), "luis@rumi.pe", "987654321", null, T1);

        assertThatThrownBy(() -> service.apply(withAnInvalidPhone)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theSameEventDeliveredAgainIsDiscarded() {
        ApplyAlertContactCommand event = contact(List.of(BUILDING_A), "luis@rumi.pe", T1);
        service.apply(event);

        assertThat(service.apply(event)).isFalse();

        assertThat(recipients.recipients).hasSize(1);
    }

    @Test
    void anOlderEventThatArrivesLateChangesNothing() {
        service.apply(contact(List.of(BUILDING_A, BUILDING_B), "luis.nuevo@rumi.pe", T2));

        assertThat(service.apply(contact(List.of(BUILDING_A), "luis@rumi.pe", T1))).isFalse();

        assertThat(recipients.recipients).extracting(AlertRecipient::email).containsOnly("luis.nuevo@rumi.pe");
        assertThat(recipients.recipients).hasSize(2);
    }

    @Test
    void aNewerEventReplacesTheBuildingsAndTheEmail() {
        service.apply(contact(List.of(BUILDING_A, BUILDING_B), "luis@rumi.pe", T1));

        service.apply(contact(List.of(BUILDING_B), "luis.nuevo@rumi.pe", T2));

        assertThat(recipients.findByBuildingId(BUILDING_A)).isEmpty();
        assertThat(recipients.findByBuildingId(BUILDING_B))
                .containsExactly(new AlertRecipient(USER_ID, BUILDING_B, "luis.nuevo@rumi.pe"));
    }

    @Test
    void withoutBuildingsEveryRowOfTheUserIsDeleted() {
        service.apply(contact(List.of(BUILDING_A, BUILDING_B), "luis@rumi.pe", T1));

        assertThat(service.apply(contact(List.of(), null, T2))).isTrue();

        assertThat(recipients.recipients).isEmpty();
        assertThat(recipients.lastChanges).containsEntry(USER_ID, T2);
    }

    @Test
    void anEmailIsRequiredWhileTheUserHasBuildings() {
        List<UUID> buildings = List.of(BUILDING_A);

        assertThatThrownBy(() -> contact(buildings, " ", T1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("An email is required while the user belongs to a building");
    }

    @Test
    void anInvalidEmailIsRejectedAndNothingIsStored() {
        ApplyAlertContactCommand event = contact(List.of(BUILDING_A), "not-an-address", T1);

        assertThatThrownBy(() -> service.apply(event)).isInstanceOf(IllegalArgumentException.class);

        assertThat(recipients.recipients).isEmpty();
        assertThat(recipients.lastChanges).isEmpty();
    }

    @Test
    void keepsTheDevicesOfTheUserAndDeletesTheOnesNoLongerListed() {
        service.apply(withDevices(USER_ID, List.of(device("token-phone", T1), device("token-browser", T1)), T1));

        service.apply(withDevices(USER_ID, List.of(device("token-browser", T2)), T2));

        assertThat(devices.findByUserId(USER_ID)).extracting(AlertDevice::token).containsExactly("token-browser");
    }

    @Test
    void anEventWithoutDevicesFromAnOlderPublisherLeavesTheDevicesAsTheyAre() {
        service.apply(withDevices(USER_ID, List.of(device("token-phone", T1)), T1));

        service.apply(contact(List.of(BUILDING_A), "luis@rumi.pe", T2));

        assertThat(devices.findByUserId(USER_ID)).hasSize(1);
    }

    @Test
    void withoutBuildingsTheDevicesAreDeletedToo() {
        service.apply(withDevices(USER_ID, List.of(device("token-phone", T1)), T1));

        service.apply(new ApplyAlertContactCommand(UUID.randomUUID(), USER_ID, List.of(), null, null, null, T2));

        assertThat(devices.devices).isEmpty();
    }

    @Test
    void aTokenMovesToItsNewOwnerAndALateEventOfThePreviousOwnerCannotTakeItBack() {
        UUID previousOwner = UUID.randomUUID();
        service.apply(withDevices(previousOwner, List.of(device("shared-token", T1)), T1));
        // The phone changed account at T2: IAM publishes the new owner with the token...
        service.apply(withDevices(USER_ID, List.of(device("shared-token", T2)), T2));
        // ...and an older event of the previous owner, still listing the token, arrives late.
        service.apply(withDevices(previousOwner, List.of(device("shared-token", T1)), T2.plusSeconds(1)));

        assertThat(devices.devices).singleElement().satisfies(device -> {
            assertThat(device.userId()).isEqualTo(USER_ID);
            assertThat(device.updatedAt()).isEqualTo(T2);
        });
    }

    @Test
    void theCommandAndTheRecipientNeverPrintTheAddress() {
        assertThat(contact(List.of(BUILDING_A), "luis.quispe@rumi.pe", T1).toString()).doesNotContain("luis");
        assertThat(new AlertRecipient(USER_ID, BUILDING_A, "luis.quispe@rumi.pe").toString())
                .contains("l***@rumi.pe").doesNotContain("luis.quispe");
    }

    private static ApplyAlertContactCommand contact(List<UUID> buildings, String email, Instant occurredAt) {
        return new ApplyAlertContactCommand(UUID.randomUUID(), USER_ID, buildings, email, null, null, occurredAt);
    }

    private static ApplyAlertContactCommand withDevices(UUID userId, List<ApplyAlertContactCommand.Device> devices,
                                                        Instant occurredAt) {
        return new ApplyAlertContactCommand(UUID.randomUUID(), userId, List.of(BUILDING_A), "luis@rumi.pe", null,
                devices, occurredAt);
    }

    private static ApplyAlertContactCommand.Device device(String token, Instant updatedAt) {
        return new ApplyAlertContactCommand.Device(token, DevicePlatform.WEB, updatedAt);
    }
}
