package com.rumi.notification.infrastructure.email;

import com.rumi.notification.domain.service.EmailMessage;
import com.rumi.notification.domain.service.EmailSendException;
import com.rumi.notification.domain.service.EmailSendException.Outcome;
import com.rumi.notification.domain.service.EmailSender;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.eclipse.angus.mail.util.MailConnectException;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;

/**
 * EmailSender over SMTP (rumi.email.provider=smtp), for Mailpit in local. One attempt per call, with the
 * connect, read and write timeouts of the JavaMailSender. Failures are classified:
 * <ul>
 *   <li>no connection (refused, unknown host, connect timeout) or a 4xx reply: TRANSIENT;</li>
 *   <li>a 5xx reply or rejected credentials: PERMANENT;</li>
 *   <li>a timeout or any other failure once the conversation started: UNKNOWN (the server may have the
 *       message).</li>
 * </ul>
 */
public class SmtpEmailSender implements EmailSender {

    private final JavaMailSender mailSender;
    private final String from;

    public SmtpEmailSender(JavaMailSender mailSender, String from) {
        this.mailSender = mailSender;
        this.from = from;
    }

    @Override
    public String send(EmailMessage message) {
        MimeMessage mime = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(mime, true, StandardCharsets.UTF_8.name());
            helper.setFrom(from);
            helper.setTo(message.to());
            helper.setSubject(message.subject());
            helper.setText(message.textBody(), message.htmlBody());
        } catch (MessagingException invalid) {
            throw new EmailSendException(Outcome.PERMANENT, "The message could not be built", invalid);
        }
        try {
            mailSender.send(mime);
            return mime.getMessageID();
        } catch (MailAuthenticationException rejected) {
            throw new EmailSendException(Outcome.PERMANENT, "SMTP authentication failed", rejected);
        } catch (MailException failure) {
            throw classify(failure);
        } catch (MessagingException noId) {
            return "smtp-sent";
        }
    }

    static EmailSendException classify(Throwable failure) {
        // JavaMailSenderImpl reports a failed send in getFailedMessages() and a failed connection as the cause.
        if (failure instanceof MailSendException sendFailure && !sendFailure.getFailedMessages().isEmpty()) {
            Exception first = sendFailure.getFailedMessages().values().iterator().next();
            EmailSendException classified = classifyCauses(first);
            return new EmailSendException(classified.outcome(), classified.getMessage(), failure);
        }
        return classifyCauses(failure);
    }

    private static EmailSendException classifyCauses(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SMTPSendFailedException reply) {
                return byReplyCode(reply.getReturnCode(), failure);
            }
            if (cause instanceof SMTPAddressFailedException reply) {
                return byReplyCode(reply.getReturnCode(), failure);
            }
            if (cause instanceof ConnectException || cause instanceof UnknownHostException
                    || cause instanceof MailConnectException) {
                return new EmailSendException(Outcome.TRANSIENT, "SMTP server not reachable", failure);
            }
            if (cause instanceof SocketTimeoutException) {
                return new EmailSendException(Outcome.UNKNOWN, "SMTP timeout", failure);
            }
        }
        return new EmailSendException(Outcome.UNKNOWN, "SMTP failure: " + failure.getClass().getSimpleName(),
                failure);
    }

    private static EmailSendException byReplyCode(int code, Throwable failure) {
        if (code >= 400 && code < 500) {
            return new EmailSendException(Outcome.TRANSIENT, "SMTP reply " + code, failure);
        }
        return new EmailSendException(Outcome.PERMANENT, "SMTP reply " + code, failure);
    }
}
