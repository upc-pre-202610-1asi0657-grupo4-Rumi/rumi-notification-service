package com.rumi.notification.infrastructure.email;

import com.rumi.notification.domain.service.EmailMessage;
import com.rumi.notification.domain.service.EmailSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Default EmailSender (rumi.email.provider=fake): nothing leaves the process. The messages are kept in memory
 * for the tests; the log says only that an email was "sent", with its key and the masked recipient, never the
 * body or the link. To read the emails while developing, use Mailpit (rumi.email.provider=smtp).
 */
public class FakeEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(FakeEmailSender.class);

    private final List<EmailMessage> sent = new ArrayList<>();

    @Override
    public synchronized String send(EmailMessage message) {
        sent.add(message);
        log.info("Fake email {} to {} (not sent: rumi.email.provider=fake)", message.idempotencyKey(),
                message.maskedRecipient());
        return "fake-" + UUID.randomUUID();
    }

    public synchronized List<EmailMessage> sent() {
        return List.copyOf(sent);
    }

    public synchronized Optional<EmailMessage> last() {
        return sent.isEmpty() ? Optional.empty() : Optional.of(sent.get(sent.size() - 1));
    }

    public synchronized void clear() {
        sent.clear();
    }
}
