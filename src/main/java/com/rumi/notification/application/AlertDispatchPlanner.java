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
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Creates the dispatches of a new alert for every member of the building (residents and administrator): one email
 * per member, one push per device of the member and one SMS per member with an alert phone, each if its channel
 * covers the severity. It runs in the transaction that raises the alert, so either both are stored or neither is; the
 * members and their devices are the ones of that moment.
 * <p>
 * SMS cost money: only the first {@code maxPerAlert} members with a phone (by user id, so the choice is stable) get
 * a PENDING SMS; the others get a SKIPPED one with the reason SMS_ALERT_CAP.
 */
public class AlertDispatchPlanner {

    private final AlertRecipientRepository recipients;
    private final AlertDeviceRepository devices;
    private final AlertDispatchRepository dispatches;
    static final String SMS_ALERT_CAP = "SMS_ALERT_CAP: more members with a phone than the SMS per alert";

    private final AlertChannelPolicy emailPolicy;
    private final AlertChannelPolicy pushPolicy;
    private final AlertChannelPolicy smsPolicy;
    private final SmsCaps smsCaps;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public AlertDispatchPlanner(AlertRecipientRepository recipients, AlertDeviceRepository devices,
                                AlertDispatchRepository dispatches, AlertChannelPolicy emailPolicy,
                                AlertChannelPolicy pushPolicy, AlertChannelPolicy smsPolicy, SmsCaps smsCaps,
                                Clock clock) {
        this.recipients = recipients;
        this.devices = devices;
        this.dispatches = dispatches;
        this.emailPolicy = emailPolicy;
        this.pushPolicy = pushPolicy;
        this.smsPolicy = smsPolicy;
        this.smsCaps = smsCaps;
        this.clock = clock;
    }

    /**
     * @return the number of dispatches created
     */
    public int plan(Alert alert) {
        boolean email = emailPolicy.covers(alert.getSeverity());
        boolean push = pushPolicy.covers(alert.getSeverity());
        boolean sms = smsPolicy.covers(alert.getSeverity());
        if (!email && !push && !sms) {
            return 0;
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        List<AlertRecipient> members = recipients.findByBuildingId(alert.getBuildingId());
        List<AlertDispatch> planned = new ArrayList<>();
        if (sms) {
            planned.addAll(smsDispatches(alert, members, now));
        }
        for (AlertRecipient recipient : members) {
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

    private List<AlertDispatch> smsDispatches(Alert alert, List<AlertRecipient> members, Instant now) {
        List<AlertRecipient> withPhone = members.stream()
                .filter(AlertRecipient::hasPhone)
                .sorted(Comparator.comparing(AlertRecipient::userId))
                .toList();
        List<AlertDispatch> sms = new ArrayList<>();
        for (int index = 0; index < withPhone.size(); index++) {
            UUID userId = withPhone.get(index).userId();
            sms.add(index < smsCaps.maxPerAlert()
                    ? AlertDispatch.pendingSms(UUID.randomUUID(), alert, userId, now)
                    : AlertDispatch.skippedSms(UUID.randomUUID(), alert, userId, SMS_ALERT_CAP, now));
        }
        return sms;
    }
}
