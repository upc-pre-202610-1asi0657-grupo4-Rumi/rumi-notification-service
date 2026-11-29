package com.rumi.notification.infrastructure.sms;

import com.rumi.notification.domain.service.SmsMessage;
import com.rumi.notification.domain.service.SmsSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * SmsSender that sends nothing (rumi.sms.provider=fake, the default): it keeps the messages in memory for the tests,
 * and the log says only that an SMS was "sent", with its key and the masked number. Its message ids start with
 * {@code fake-sms-}.
 */
public class FakeSmsSender implements SmsSender {

    private static final Logger LOGGER = LoggerFactory.getLogger(FakeSmsSender.class);

    private final List<SmsMessage> sent = new CopyOnWriteArrayList<>();

    @Override
    public String send(SmsMessage message) {
        sent.add(message);
        LOGGER.info("Fake SMS {} to {} (not sent: rumi.sms.provider=fake)", message.idempotencyKey(),
                message.maskedRecipient());
        return "fake-sms-" + UUID.randomUUID();
    }

    public List<SmsMessage> sent() {
        return List.copyOf(sent);
    }
}
