package com.rumi.notification.application;

import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertDevice;
import com.rumi.notification.domain.model.AlertDispatch;
import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.model.DispatchChannel;
import com.rumi.notification.domain.repository.AlertDeviceRepository;
import com.rumi.notification.domain.repository.AlertDispatchRepository;
import com.rumi.notification.domain.repository.AlertRecipientRepository;
import com.rumi.notification.domain.repository.AlertRepository;
import com.rumi.notification.domain.service.AlertEmailComposer;
import com.rumi.notification.domain.service.AlertPushComposer;
import com.rumi.notification.domain.service.EmailMessage;
import com.rumi.notification.domain.service.EmailSendException;
import com.rumi.notification.domain.service.EmailSender;
import com.rumi.notification.domain.service.PushGatewayClient;
import com.rumi.notification.domain.service.PushMessage;
import com.rumi.notification.domain.service.PushSendException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Sends the due dispatches of one channel. Each run locks a batch of that channel (FOR UPDATE SKIP LOCKED), sends one
 * message per dispatch and stores the result, in one transaction: dispatchers running in parallel take different
 * rows, and each channel has its own dispatcher so that emails waiting never delay a push.
 * <ul>
 *   <li>The address and the token are read from the recipients and the devices when sending, so alert_dispatches
 *       never holds them. If the user is no longer in the building, or the device is gone or belongs to another
 *       user now, the dispatch is SKIPPED.</li>
 *   <li>A dispatch still pending {@code maxDelay} after the alert was raised is SKIPPED (expired). A push asks the
 *       provider to give up at the same moment (time to live).</li>
 *   <li>A failure that retrying can fix is retried with backoff (at least the Retry-After of the provider); a
 *       permanent one is FAILED; an unknown one (the provider may have the message) is UNKNOWN and never retried, so
 *       the message is not sent twice. A device token the provider rejects is forgotten.</li>
 * </ul>
 * If the process stops after sending and before the commit, the dispatch is sent again (at least once).
 */
public class AlertDispatchService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AlertDispatchService.class);
    private static final Duration MIN_TIME_TO_LIVE = Duration.ofMinutes(1);

    private final AlertDispatchRepository dispatches;
    private final AlertRepository alerts;
    private final AlertRecipientRepository recipients;
    private final AlertDeviceRepository devices;
    private final AlertEmailComposer emailComposer;
    private final EmailSender emailSender;
    private final AlertPushComposer pushComposer;
    private final PushGatewayClient pushClient;
    private final AlertChannelPolicy emailPolicy;
    private final AlertChannelPolicy pushPolicy;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public AlertDispatchService(AlertDispatchRepository dispatches, AlertRepository alerts,
                                AlertRecipientRepository recipients, AlertDeviceRepository devices,
                                AlertEmailComposer emailComposer, EmailSender emailSender,
                                AlertPushComposer pushComposer, PushGatewayClient pushClient,
                                AlertChannelPolicy emailPolicy, AlertChannelPolicy pushPolicy, Clock clock) {
        this.dispatches = dispatches;
        this.alerts = alerts;
        this.recipients = recipients;
        this.devices = devices;
        this.emailComposer = emailComposer;
        this.emailSender = emailSender;
        this.pushComposer = pushComposer;
        this.pushClient = pushClient;
        this.emailPolicy = emailPolicy;
        this.pushPolicy = pushPolicy;
        this.clock = clock;
    }

    /**
     * Sends one batch of due dispatches of the channel.
     *
     * @return the number of messages sent in this run
     */
    @Transactional
    public int dispatchBatch(DispatchChannel channel, int batchSize) {
        Instant now = Timestamps.now(clock);
        List<AlertDispatch> due = dispatches.lockNextDue(channel, now, batchSize);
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
        AlertChannelPolicy policy = dispatch.getChannel() == DispatchChannel.PUSH ? pushPolicy : emailPolicy;
        Optional<Alert> alert = alerts.findById(dispatch.getAlertId());
        if (alert.isEmpty()) {
            dispatch.skip("Alert not found");
            return;
        }
        Instant expiresAt = alert.get().getCreatedAt().plus(policy.maxDelay());
        if (now.isAfter(expiresAt)) {
            dispatch.skip("Expired: still pending " + policy.maxDelay() + " after the alert");
            LOGGER.warn("Alert {} {} to user {} skipped: still pending {} after the alert", dispatch.getChannel(),
                    dispatch.getAlertId(), dispatch.getUserId(), policy.maxDelay());
            return;
        }
        Optional<AlertRecipient> recipient = recipients.find(dispatch.getUserId(), dispatch.getBuildingId());
        if (recipient.isEmpty()) {
            dispatch.skip("The user no longer gets the alerts of the building");
            return;
        }
        if (dispatch.getChannel() == DispatchChannel.PUSH) {
            push(dispatch, alert.get(), Duration.between(now, expiresAt), now);
        } else {
            email(dispatch, alert.get(), recipient.get(), now);
        }
    }

    private void email(AlertDispatch dispatch, Alert alert, AlertRecipient recipient, Instant now) {
        EmailMessage message = null;
        try {
            message = emailComposer.compose(alert, recipient, dispatch.idempotencyKey());
            dispatch.markSent(emailSender.send(message), now);
            LOGGER.info("Alert {} emailed to user {} ({})",
                    dispatch.getAlertId(), dispatch.getUserId(), message.maskedRecipient());
        } catch (EmailSendException failure) {
            String error = failure.outcome() + ": " + failure.getMessage();
            switch (failure.outcome()) {
                case TRANSIENT -> dispatch.recordTransientFailure(error, now, emailPolicy.maxAttempts(),
                        emailPolicy.initialBackoff(), emailPolicy.maxBackoff());
                case PERMANENT -> dispatch.fail(error);
                case UNKNOWN -> dispatch.markUnknown(error);
            }
            LOGGER.warn("Alert email {} to user {} not sent ({} after {} attempt(s)): {}", dispatch.getAlertId(),
                    dispatch.getUserId(), dispatch.getStatus(), dispatch.getAttempts(), error);
        } catch (RuntimeException unexpected) {
            failUnexpectedly(dispatch, unexpected, message == null ? "while writing the email"
                    : "while sending the email");
        }
    }

    private void push(AlertDispatch dispatch, Alert alert, Duration timeLeft, Instant now) {
        Optional<AlertDevice> device = devices.findById(dispatch.getDeviceId())
                .filter(found -> found.userId().equals(dispatch.getUserId()));
        if (device.isEmpty()) {
            dispatch.skip("The device is no longer registered for the user");
            return;
        }
        PushMessage message = null;
        try {
            message = pushComposer.compose(alert, device.get(), dispatch.idempotencyKey(),
                    timeLeft.compareTo(MIN_TIME_TO_LIVE) < 0 ? MIN_TIME_TO_LIVE : timeLeft);
            dispatch.markSent(pushClient.send(message), now);
            LOGGER.info("Alert {} pushed to user {} (device {})",
                    dispatch.getAlertId(), dispatch.getUserId(), message.maskedToken());
        } catch (PushSendException failure) {
            String error = failure.outcome() + ": " + failure.getMessage();
            switch (failure.outcome()) {
                case TRANSIENT -> dispatch.recordTransientFailure(error, now, pushPolicy.maxAttempts(),
                        pushPolicy.initialBackoff(), pushPolicy.maxBackoff(), failure.retryAfter());
                case PERMANENT -> dispatch.fail(error);
                case UNKNOWN -> dispatch.markUnknown(error);
            }
            if (failure.tokenRejected()) {
                devices.delete(device.get().id());
            }
            LOGGER.warn("Alert push {} to user {} (device {}) not sent ({} after {} attempt(s)): {}{}",
                    dispatch.getAlertId(), dispatch.getUserId(), PushMessage.mask(device.get().token()),
                    dispatch.getStatus(), dispatch.getAttempts(), error,
                    failure.tokenRejected() ? "; the device was forgotten" : "");
        } catch (RuntimeException unexpected) {
            failUnexpectedly(dispatch, unexpected, message == null ? "while writing the push"
                    : "while sending the push");
        }
    }

    /** A bug (for example, in a template) must not roll back the whole batch and block the other messages. */
    private static void failUnexpectedly(AlertDispatch dispatch, RuntimeException unexpected, String when) {
        String error = "Unexpected " + unexpected.getClass().getSimpleName() + " " + when;
        dispatch.fail(error);
        LOGGER.error("Alert {} {} to user {} failed: {}", dispatch.getChannel(), dispatch.getAlertId(),
                dispatch.getUserId(), error, unexpected);
    }
}
