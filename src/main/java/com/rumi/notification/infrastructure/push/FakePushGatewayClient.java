package com.rumi.notification.infrastructure.push;

import com.rumi.notification.domain.service.PushGatewayClient;
import com.rumi.notification.domain.service.PushMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * PushGatewayClient that sends nothing (rumi.push.provider=fake, the default): it keeps the messages in memory for
 * the tests, and the log says only that a push was "sent", with its key and the last characters of the token.
 */
public class FakePushGatewayClient implements PushGatewayClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(FakePushGatewayClient.class);

    private final List<PushMessage> sent = new CopyOnWriteArrayList<>();

    @Override
    public String send(PushMessage message) {
        sent.add(message);
        LOGGER.info("Fake push {} to device {} (not sent: rumi.push.provider=fake)", message.idempotencyKey(),
                message.maskedToken());
        return "fake-" + UUID.randomUUID();
    }

    public List<PushMessage> sent() {
        return List.copyOf(sent);
    }
}
