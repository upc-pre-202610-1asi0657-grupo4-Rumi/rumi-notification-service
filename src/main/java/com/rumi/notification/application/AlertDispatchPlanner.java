package com.rumi.notification.application;

import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertDispatch;
import com.rumi.notification.domain.model.DispatchChannel;
import com.rumi.notification.domain.repository.AlertDispatchRepository;
import com.rumi.notification.domain.repository.AlertRecipientRepository;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * Creates the email dispatches of a new alert: one PENDING dispatch per member of the building (residents and
 * administrator), if the severity is emailed. It runs in the transaction that raises the alert, so either both are
 * stored or neither is; the recipients are the members at that moment.
 */
public class AlertDispatchPlanner {

    private final AlertRecipientRepository recipients;
    private final AlertDispatchRepository dispatches;
    private final AlertEmailPolicy policy;
    private final Clock clock;

    public AlertDispatchPlanner(AlertRecipientRepository recipients, AlertDispatchRepository dispatches,
                                AlertEmailPolicy policy, Clock clock) {
        this.recipients = recipients;
        this.dispatches = dispatches;
        this.policy = policy;
        this.clock = clock;
    }

    /**
     * @return the number of dispatches created
     */
    public int plan(Alert alert) {
        if (!policy.emails(alert.getSeverity())) {
            return 0;
        }
        List<AlertDispatch> planned = recipients.findByBuildingId(alert.getBuildingId()).stream()
                .map(recipient -> AlertDispatch.pending(
                        UUID.randomUUID(), alert, recipient.userId(), DispatchChannel.EMAIL, clock.instant()))
                .toList();
        dispatches.addAll(planned);
        return planned.size();
    }
}
