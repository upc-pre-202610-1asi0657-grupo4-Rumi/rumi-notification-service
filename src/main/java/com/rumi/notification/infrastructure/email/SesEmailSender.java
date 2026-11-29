package com.rumi.notification.infrastructure.email;

import com.rumi.notification.domain.service.EmailMessage;
import com.rumi.notification.domain.service.EmailSendException;
import com.rumi.notification.domain.service.EmailSendException.Outcome;
import com.rumi.notification.domain.service.EmailSender;
import software.amazon.awssdk.core.exception.ApiCallAttemptTimeoutException;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.AccountSuspendedException;
import software.amazon.awssdk.services.sesv2.model.BadRequestException;
import software.amazon.awssdk.services.sesv2.model.LimitExceededException;
import software.amazon.awssdk.services.sesv2.model.MailFromDomainNotVerifiedException;
import software.amazon.awssdk.services.sesv2.model.MessageRejectedException;
import software.amazon.awssdk.services.sesv2.model.MessageTag;
import software.amazon.awssdk.services.sesv2.model.NotFoundException;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;
import software.amazon.awssdk.services.sesv2.model.SendingPausedException;
import software.amazon.awssdk.services.sesv2.model.SesV2Exception;
import software.amazon.awssdk.services.sesv2.model.TooManyRequestsException;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;

/**
 * EmailSender over Amazon SES v2 (rumi.email.provider=ses). The client comes from EmailConfiguration: region
 * us-east-1 by default, credentials from the default AWS chain (environment, profile or the role of the
 * instance; never in the code), call timeouts and no SDK retries (the dispatch relay retries). Failures:
 * <ul>
 *   <li>throttling (TooManyRequests), a 5xx answer or no connection: TRANSIENT;</li>
 *   <li>rejected message, unverified sender, suspended or paused account, daily quota, bad request: PERMANENT;</li>
 *   <li>a timeout once the request was sent, or anything else: UNKNOWN (SES may have taken it and has no
 *       idempotency key, so a retry could deliver it twice).</li>
 * </ul>
 */
public class SesEmailSender implements EmailSender {

    static final String KEY_TAG = "rumi-idempotency-key";

    private final SesV2Client client;
    private final String from;
    private final String configurationSet;

    public SesEmailSender(SesV2Client client, String from, String configurationSet) {
        this.client = client;
        this.from = from;
        this.configurationSet = configurationSet == null || configurationSet.isBlank() ? null : configurationSet;
    }

    @Override
    public String send(EmailMessage message) {
        String charset = StandardCharsets.UTF_8.name();
        SendEmailRequest request = SendEmailRequest.builder()
                .fromEmailAddress(from)
                .destination(destination -> destination.toAddresses(message.to()))
                .content(content -> content.simple(simple -> simple
                        .subject(subject -> subject.data(message.subject()).charset(charset))
                        .body(body -> body
                                .html(html -> html.data(message.htmlBody()).charset(charset))
                                .text(text -> text.data(message.textBody()).charset(charset)))))
                .emailTags(MessageTag.builder().name(KEY_TAG).value(tagValue(message.idempotencyKey())).build())
                .configurationSetName(configurationSet)
                .build();
        try {
            return client.sendEmail(request).messageId();
        } catch (TooManyRequestsException throttled) {
            throw new EmailSendException(Outcome.TRANSIENT, "SES throttled the request", throttled);
        } catch (MessageRejectedException | MailFromDomainNotVerifiedException | AccountSuspendedException
                 | SendingPausedException | LimitExceededException | BadRequestException
                 | NotFoundException rejected) {
            throw new EmailSendException(Outcome.PERMANENT, "SES rejected the email: "
                    + rejected.getClass().getSimpleName(), rejected);
        } catch (SesV2Exception other) {
            Outcome outcome = other.statusCode() >= 500 ? Outcome.TRANSIENT : Outcome.PERMANENT;
            throw new EmailSendException(outcome, "SES answered " + other.statusCode(), other);
        } catch (ApiCallTimeoutException | ApiCallAttemptTimeoutException timeout) {
            throw new EmailSendException(Outcome.UNKNOWN, "SES did not answer in time", timeout);
        } catch (SdkClientException client) {
            if (hasCause(client, ConnectException.class) || hasCause(client, UnknownHostException.class)) {
                throw new EmailSendException(Outcome.TRANSIENT, "SES not reachable", client);
            }
            throw new EmailSendException(Outcome.UNKNOWN, "SES client failure", client);
        }
    }

    /** Tag values allow only letters, digits, '_' and '-'. */
    static String tagValue(String idempotencyKey) {
        String value = idempotencyKey.replaceAll("[^A-Za-z0-9_-]", "-");
        return value.length() <= 256 ? value : value.substring(0, 256);
    }

    private static boolean hasCause(Throwable failure, Class<? extends Throwable> type) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
        }
        return false;
    }
}
