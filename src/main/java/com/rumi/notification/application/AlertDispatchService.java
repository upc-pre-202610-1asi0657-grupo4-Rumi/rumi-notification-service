package com.rumi.notification.application;

import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertDispatch;
import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.repository.AlertDispatchRepository;
import com.rumi.notification.domain.repository.AlertRecipientRepository;
import com.rumi.notification.domain.repository.AlertRepository;
import com.rumi.notification.domain.service.AlertEmailComposer;
import com.rumi.notification.domain.service.EmailMessage;
import com.rumi.notification.domain.service.EmailSendException;
import com.rumi.notification.domain.service.EmailSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Sends the due email dispatches. Each run locks a batch (FOR UPDATE SKIP LOCKED), sends one email per dispatch and
 * stores the result, in one transaction: dispatchers running in parallel take different rows.
 * <ul>
 *   <li>The address is read from the recipients when sending, so alert_dispatches never holds it. If the user is
 *       no longer in the building, the dispatch is SKIPPED.</li>
 *   <li>A dispatch still pending {@code maxDelay} after the alert was raised is SKIPPED (expired).</li>
 *   <li>A failure that retrying can fix is retried with backoff; a permanent one is FAILED; an unknown one (the
 *       provider may have the message) is UNKNOWN and never retried, so the email is not sent twice.</li>
 * </ul>
 * If the process stops after sending and before the commit, the dispatch is sent again (at least once).
 */
public class AlertDispatchService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AlertDispatchService.class);

    private final AlertDispatchRepository dispatches;
    private final AlertRepository alerts;
    private final AlertRecipientRepository recipients;
    private final AlertEmailComposer composer;
    private final EmailSender sender;
    private final AlertEmailPolicy policy;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public AlertDispatchService(AlertDispatchRepository dispatches, AlertRepository alerts,
                                AlertRecipientRepository recipients, AlertEmailComposer composer, EmailSender sender,
                                AlertEmailPolicy policy, Clock clock) {
        this.dispatches = dispatches;
        this.alerts = alerts;
        this.recipients = recipients;
        this.composer = composer;
        this.sender = sender;
        this.policy = policy;
        this.clock = clock;
    }

    /**
     * Sends one batch of due dispatches.
     *
     * @return the number of emails sent in this run
     */
    @Transactional
    public int dispatchBatch(int batchSize) {
        Instant now = clock.instant();
        List<AlertDispatch> due = dispatches.lockNextDue(now, batchSize);
        int sent = 0;
        for (AlertDispatch dispatch : due) {
            deliver(dispatch, now);
            dispatches.update(dispatch);
            if (dispatch.getSentAt() != null) {
                sent++;
            }
        }
        return sent;
    }

    private void deliver(AlertDispatch dispatch, Instant now) {
        Optional<Alert> alert = alerts.findById(dispatch.getAlertId());
        if (alert.isEmpty()) {
            dispatch.skip("Alert not found");
            return;
        }
        if (now.isAfter(alert.get().getCreatedAt().plus(policy.maxDelay()))) {
            dispatch.skip("Expired: still pending " + policy.maxDelay() + " after the alert");
            LOGGER.warn("Alert email {} to user {} skipped: still pending {} after the alert",
                    dispatch.getAlertId(), dispatch.getUserId(), policy.maxDelay());
            return;
        }
        Optional<AlertRecipient> recipient = recipients.find(dispatch.getUserId(), dispatch.getBuildingId());
        if (recipient.isEmpty()) {
            dispatch.skip("The user no longer gets the alerts of the building");
            return;
        }
        EmailMessage message = null;
        try {
            message = composer.compose(alert.get(), recipient.get(), dispatch.idempotencyKey());
            dispatch.markSent(sender.send(message), now);
            LOGGER.info("Alert {} emailed to user {} ({})",
                    dispatch.getAlertId(), dispatch.getUserId(), message.maskedRecipient());
        } catch (EmailSendException failure) {
            String error = failure.outcome() + ": " + failure.getMessage();
            switch (failure.outcome()) {
                case TRANSIENT -> dispatch.recordTransientFailure(error, now, policy.maxAttempts(),
                        policy.initialBackoff(), policy.maxBackoff());
                case PERMANENT -> dispatch.fail(error);
                case UNKNOWN -> dispatch.markUnknown(error);
            }
            LOGGER.warn("Alert email {} to user {} not sent ({} after {} attempt(s)): {}", dispatch.getAlertId(),
                    dispatch.getUserId(), dispatch.getStatus(), dispatch.getAttempts(), error);
        } catch (RuntimeException unexpected) {
            // A bug (for example, in a template) must not roll back the whole batch and block the other emails.
            String error = "Unexpected " + unexpected.getClass().getSimpleName()
                    + (message == null ? " while writing the email" : " while sending the email");
            dispatch.fail(error);
            LOGGER.error("Alert email {} to user {} failed: {}", dispatch.getAlertId(), dispatch.getUserId(), error,
                    unexpected);
        }
    }
}
