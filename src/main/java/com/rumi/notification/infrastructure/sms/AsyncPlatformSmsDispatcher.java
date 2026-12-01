package com.rumi.notification.infrastructure.sms;

import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.service.PlatformSmsDispatcher;
import com.rumi.notification.domain.service.SmsMessage;
import com.rumi.notification.domain.service.SmsSendException;
import com.rumi.notification.domain.service.SmsSender;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Sends a platform SMS (T10e) through {@link SmsSender} once the transaction that recorded it commits, on another
 * thread so the answer does not wait for the provider. One attempt per recipient and no retries: SendTextMessage has
 * no idempotency key, so a retry could send it twice. Each outcome is logged with the masked number only.
 */
@Component
public class AsyncPlatformSmsDispatcher implements PlatformSmsDispatcher {

    static final Duration TIME_TO_LIVE = Duration.ofHours(1);
    private static final Logger LOGGER = LoggerFactory.getLogger(AsyncPlatformSmsDispatcher.class);

    private final SmsSender sender;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public AsyncPlatformSmsDispatcher(SmsSender sender) {
        this.sender = sender;
    }

    @Override
    public void dispatch(UUID campaignId, String text, List<AlertRecipient> recipients) {
        List<AlertRecipient> copy = List.copyOf(recipients);
        Runnable send = () -> executor.execute(() -> copy.forEach(recipient -> send(campaignId, text, recipient)));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    void send(UUID campaignId, String text, AlertRecipient recipient) {
        String key = "platform-sms:" + campaignId + ":" + recipient.userId();
        try {
            SmsMessage message = new SmsMessage(recipient.phone(), text, TIME_TO_LIVE, key);
            sender.send(message);
            LOGGER.info("Platform SMS {} sent to user {} ({})", campaignId, recipient.userId(),
                    message.maskedRecipient());
        } catch (SmsSendException failure) {
            LOGGER.warn("Platform SMS {} to user {} ({}) not sent: {} {}", campaignId, recipient.userId(),
                    SmsMessage.mask(recipient.phone()), failure.outcome(), failure.getMessage());
        } catch (RuntimeException unexpected) {
            LOGGER.error("Platform SMS {} to user {} failed: {}", campaignId, recipient.userId(),
                    unexpected.getClass().getSimpleName());
        }
    }

    @PreDestroy
    void shutdown() throws InterruptedException {
        executor.shutdown();
        executor.awaitTermination(10, TimeUnit.SECONDS);
    }
}
