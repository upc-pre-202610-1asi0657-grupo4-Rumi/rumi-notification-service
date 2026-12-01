package com.rumi.notification.infrastructure.email;

import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.util.GreenMailUtil;
import com.icegreen.greenmail.util.ServerSetupTest;
import com.rumi.notification.domain.service.EmailMessage;
import com.rumi.notification.domain.service.EmailSendException;
import com.rumi.notification.domain.service.EmailSendException.Outcome;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.mail.MailSendException;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SmtpEmailSenderTest {

    @RegisterExtension
    static final GreenMailExtension SMTP = new GreenMailExtension(ServerSetupTest.SMTP);

    static final EmailMessage MESSAGE = new EmailMessage("ana.torres@rumi.pe", "[Rumi] Alerta CRÍTICA en tu edificio",
            "<p>Hola, Ana: <a href=\"http://x/alerts/1\">enlace</a></p>", "Hola, Ana: http://x/alerts/1",
            "alert:1");

    @Test
    void sendsAnHtmlAndTextEmailInUtf8() throws Exception {
        String messageId = sender(SMTP.getSmtp().getPort()).send(MESSAGE);

        MimeMessage received = SMTP.getReceivedMessages()[0];
        assertThat(messageId).isEqualTo(received.getMessageID());
        assertThat(received.getSubject()).isEqualTo("[Rumi] Alerta CRÍTICA en tu edificio");
        assertThat(received.getFrom()[0].toString()).isEqualTo("Rumi <no-reply@rumi.local>");
        assertThat(received.getAllRecipients()[0].toString()).isEqualTo("ana.torres@rumi.pe");
        String body = GreenMailUtil.getBody(received);
        assertThat(body).contains("text/plain").contains("text/html");
        assertThat(received.getContent()).isInstanceOf(MimeMultipart.class);
    }

    @Test
    void aServerThatIsNotListeningIsTransient() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        assertThatThrownBy(() -> sender(closedPort).send(MESSAGE))
                .isInstanceOfSatisfying(EmailSendException.class,
                        failure -> assertThat(failure.outcome()).isEqualTo(Outcome.TRANSIENT));
    }

    @Test
    void classifiesTheReplyCodes() {
        assertThat(SmtpEmailSender.classify(failedSend(451)).outcome()).isEqualTo(Outcome.TRANSIENT);
        assertThat(SmtpEmailSender.classify(failedSend(550)).outcome()).isEqualTo(Outcome.PERMANENT);
    }

    @Test
    void aTimeoutAfterConnectingIsUnknown() {
        MailSendException timeout = new MailSendException("timeout", new SocketTimeoutException("Read timed out"));

        assertThat(SmtpEmailSender.classify(timeout).outcome()).isEqualTo(Outcome.UNKNOWN);
    }

    private static MailSendException failedSend(int code) {
        Exception reply = new SMTPSendFailedException("DATA", code, code + " reply", null, null, null, null);
        return new MailSendException(Map.of(new Object(), reply));
    }

    private static SmtpEmailSender sender(int port) {
        EmailProperties properties = new EmailProperties("smtp", "Rumi <no-reply@rumi.local>",
                new EmailProperties.Smtp("127.0.0.1", port, Duration.ofSeconds(2), Duration.ofSeconds(2)), null);
        return new EmailConfiguration().smtpEmailSender(properties);
    }
}
