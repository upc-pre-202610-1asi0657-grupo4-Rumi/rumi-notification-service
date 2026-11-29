package com.rumi.notification.application;

import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertDevice;
import com.rumi.notification.domain.model.AlertDispatch;
import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.repository.AlertDeviceRepository;
import com.rumi.notification.domain.repository.AlertDispatchRepository;
import com.rumi.notification.domain.repository.AlertRecipientRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Creates the dispatches of a new alert for every member of the building (residents and administrator): one email
 * per member and one push per device of the member, each if its channel covers the severity. It runs in the
 * transaction that raises the alert, so either both are stored or neither is; the members and their devices are the
 * ones of that moment.
 */
public class AlertDispatchPlanner {

    private final AlertRecipientRepository recipients;
    private final AlertDeviceRepository devices;
    private final AlertDispatchRepository dispatches;
    private final AlertChannelPolicy emailPolicy;
    private final AlertChannelPolicy pushPolicy;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public AlertDispatchPlanner(AlertRecipientRepository recipients, AlertDeviceRepository devices,
                                AlertDispatchRepository dispatches, AlertChannelPolicy emailPolicy,
                                AlertChannelPolicy pushPolicy, Clock clock) {
        this.recipients = recipients;
        this.devices = devices;
        this.dispatches = dispatches;
        this.emailPolicy = emailPolicy;
        this.pushPolicy = pushPolicy;
        this.clock = clock;
    }

    /**
     * @return the number of dispatches created
     */
    public int plan(Alert alert) {
        boolean email = emailPolicy.covers(alert.getSeverity());
        boolean push = pushPolicy.covers(alert.getSeverity());
        if (!email && !push) {
            return 0;
        }
        Instant now = clock.instant();
        List<AlertDispatch> planned = new ArrayList<>();
        for (AlertRecipient recipient : recipients.findByBuildingId(alert.getBuildingId())) {
            if (push) {
                for (AlertDevice device : devices.findByUserId(recipient.userId())) {
                    planned.add(AlertDispatch.pendingPush(UUID.randomUUID(), alert, recipient.userId(), device.id(),
                            now));
                }
            }
            if (email) {
                planned.add(AlertDispatch.pendingEmail(UUID.randomUUID(), alert, recipient.userId(), now));
            }
        }
        dispatches.addAll(planned);
        return planned.size();
    }
}
