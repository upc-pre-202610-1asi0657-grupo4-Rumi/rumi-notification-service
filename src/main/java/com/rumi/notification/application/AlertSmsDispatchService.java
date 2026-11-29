package com.rumi.notification.application;

import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertDispatch;
import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.model.DispatchChannel;
import com.rumi.notification.domain.model.DispatchStatus;
import com.rumi.notification.domain.repository.AlertDispatchRepository;
import com.rumi.notification.domain.repository.AlertRecipientRepository;
import com.rumi.notification.domain.repository.AlertRepository;
import com.rumi.notification.domain.service.AlertSmsComposer;
import com.rumi.notification.domain.service.SmsMessage;
import com.rumi.notification.domain.service.SmsSendException;
import com.rumi.notification.domain.service.SmsSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/**
 * Sends the due SMS dispatches, apart from the email and push dispatchers. Each run locks a batch of SMS dispatches
 * (FOR UPDATE SKIP LOCKED), takes the lock of the SMS budget and sends one SMS per dispatch, in one transaction.
 * <ul>
 *   <li>The phone is read from the recipient when sending, so alert_dispatches never holds it. If the user left the
 *       building or withdrew its consent (no phone), the dispatch is SKIPPED.</li>
 *   <li>A dispatch still pending {@code maxDelay} after the alert is SKIPPED (expired). The provider is asked to give
 *       up at the same moment (time to live).</li>
 *   <li>Past {@code maxPerHour} SMS sent in the last hour (SENT or UNKNOWN, across instances), a due SMS is SKIPPED
 *       with SMS_HOURLY_CAP and a WARN, so a bug cannot empty the balance.</li>
 *   <li>A failure that retrying can fix is retried with backoff; a permanent one is FAILED; an unknown one (the
 *       provider may have sent it and has no idempotency key) is UNKNOWN and never retried, so no SMS goes twice.</li>
 * </ul>
 * The phone and the text never reach the logs: only the masked number.
 */
public class AlertSmsDispatchService {

    static final String SMS_HOURLY_CAP = "SMS_HOURLY_CAP: the SMS per hour were already sent";

    private static final Logger LOGGER = LoggerFactory.getLogger(AlertSmsDispatchService.class);
    private static final Duration MIN_TIME_TO_LIVE = Duration.ofMinutes(1);
    private static final Duration HOUR = Duration.ofHours(1);

    private final AlertDispatchRepository dispatches;
    private final AlertRepository alerts;
    private final AlertRecipientRepository recipients;
    private final AlertSmsComposer composer;
    private final SmsSender sender;
    private final AlertChannelPolicy policy;
    private final SmsCaps caps;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public AlertSmsDispatchService(AlertDispatchRepository dispatches, AlertRepository alerts,
                                   AlertRecipientRepository recipients, AlertSmsComposer composer, SmsSender sender,
                                   AlertChannelPolicy policy, SmsCaps caps, Clock clock) {
        this.dispatches = dispatches;
        this.alerts = alerts;
        this.recipients = recipients;
        this.composer = composer;
        this.sender = sender;
        this.policy = policy;
        this.caps = caps;
        this.clock = clock;
    }

    /**
     * Sends one batch of due SMS dispatches.
     *
     * @return the number of SMS sent in this run
     */
    @Transactional
    public int dispatchBatch(int batchSize) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        List<AlertDispatch> due = dispatches.lockNextDue(DispatchChannel.SMS, now, batchSize);
        if (due.isEmpty()) {
            return 0;
        }
        int sentLastHour = dispatches.lockSmsBudgetAndCountSentSince(now.minus(HOUR));
        int sent = 0;
        boolean capWarned = false;
        for (AlertDispatch dispatch : due) {
            Optional<Alert> alert = alerts.findById(dispatch.getAlertId());
            Optional<AlertRecipient> recipient = recipients.find(dispatch.getUserId(), dispatch.getBuildingId());
            if (alert.isEmpty()) {
                dispatch.skip("Alert not found");
            } else if (expired(alert.get(), now)) {
                dispatch.skip("Expired: still pending " + policy.maxDelay() + " after the alert");
                LOGGER.warn("Alert SMS {} to user {} skipped: still pending {} after the alert",
                        dispatch.getAlertId(), dispatch.getUserId(), policy.maxDelay());
            } else if (recipient.isEmpty() || !recipient.get().hasPhone()) {
                dispatch.skip("The user no longer gets SMS of the building (left it or withdrew its consent)");
            } else if (sentLastHour >= caps.maxPerHour()) {
                dispatch.skip(SMS_HOURLY_CAP);
                if (!capWarned) {
                    LOGGER.warn("Alert SMS skipped: {} SMS were sent in the last hour (cap {})", sentLastHour,
                            caps.maxPerHour());
                    capWarned = true;
                }
            } else {
                send(dispatch, alert.get(), recipient.get().phone(), now);
                if (dispatch.getStatus() == DispatchStatus.SENT || dispatch.getStatus() == DispatchStatus.UNKNOWN) {
                    sentLastHour++;
                }
            }
            dispatches.update(dispatch);
            if (dispatch.getSentAt() != null) {
                sent++;
            }
        }
        return sent;
    }

    private boolean expired(Alert alert, Instant now) {
        return now.isAfter(alert.getCreatedAt().plus(policy.maxDelay()));
    }

    private void send(AlertDispatch dispatch, Alert alert, String phone, Instant now) {
        Duration timeLeft = Duration.between(now, alert.getCreatedAt().plus(policy.maxDelay()));
        SmsMessage message = null;
        try {
            message = composer.compose(alert, phone, dispatch.idempotencyKey(),
                    timeLeft.compareTo(MIN_TIME_TO_LIVE) < 0 ? MIN_TIME_TO_LIVE : timeLeft);
            dispatch.markSent(sender.send(message), now);
            LOGGER.info("Alert {} sent by SMS to user {} ({})", dispatch.getAlertId(), dispatch.getUserId(),
                    message.maskedRecipient());
        } catch (SmsSendException failure) {
            String error = failure.outcome() + ": " + failure.getMessage();
            switch (failure.outcome()) {
                case TRANSIENT -> dispatch.recordTransientFailure(error, now, policy.maxAttempts(),
                        policy.initialBackoff(), policy.maxBackoff());
                case PERMANENT -> dispatch.fail(error);
                case UNKNOWN -> dispatch.markUnknown(error);
            }
            LOGGER.warn("Alert SMS {} to user {} ({}) not sent ({} after {} attempt(s)): {}", dispatch.getAlertId(),
                    dispatch.getUserId(), SmsMessage.mask(phone), dispatch.getStatus(), dispatch.getAttempts(),
                    error);
        } catch (RuntimeException unexpected) {
            String error = "Unexpected " + unexpected.getClass().getSimpleName()
                    + (message == null ? " while writing the SMS" : " while sending the SMS");
            dispatch.fail(error);
            LOGGER.error("Alert SMS {} to user {} failed: {}", dispatch.getAlertId(), dispatch.getUserId(), error,
                    unexpected);
        }
    }
}
