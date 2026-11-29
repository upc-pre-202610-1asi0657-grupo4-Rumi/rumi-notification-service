package com.rumi.notification.infrastructure.sms;

import com.rumi.notification.domain.service.SmsMessage;
import com.rumi.notification.domain.service.SmsSendException;
import com.rumi.notification.domain.service.SmsSendException.Outcome;
import com.rumi.notification.domain.service.SmsSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.exception.ApiCallAttemptTimeoutException;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.pinpointsmsvoicev2.PinpointSmsVoiceV2Client;
import software.amazon.awssdk.services.pinpointsmsvoicev2.model.AccessDeniedException;
import software.amazon.awssdk.services.pinpointsmsvoicev2.model.ConflictException;
import software.amazon.awssdk.services.pinpointsmsvoicev2.model.InternalServerException;
import software.amazon.awssdk.services.pinpointsmsvoicev2.model.MessageType;
import software.amazon.awssdk.services.pinpointsmsvoicev2.model.PinpointSmsVoiceV2Exception;
import software.amazon.awssdk.services.pinpointsmsvoicev2.model.ResourceNotFoundException;
import software.amazon.awssdk.services.pinpointsmsvoicev2.model.SendTextMessageRequest;
import software.amazon.awssdk.services.pinpointsmsvoicev2.model.ServiceQuotaExceededException;
import software.amazon.awssdk.services.pinpointsmsvoicev2.model.ServiceQuotaExceededExceptionReason;
import software.amazon.awssdk.services.pinpointsmsvoicev2.model.ThrottlingException;
import software.amazon.awssdk.services.pinpointsmsvoicev2.model.ValidationException;

import java.net.ConnectException;
import java.net.UnknownHostException;

/**
 * SmsSender over AWS End User Messaging SMS (API pinpoint-sms-voice-v2, {@code SendTextMessage};
 * rumi.sms.provider=aws). Not the SMS API of SNS. The client comes from SmsConfiguration: region us-east-1 by default,
 * credentials from the default AWS chain (never in the code), call timeouts and no SDK retries (the SMS dispatcher
 * retries). Each SMS is {@code TRANSACTIONAL}, with no origination identity (Peru has no sender ID or long code: it
 * goes through a shared number), a time to live until the alert expires and an optional maximum price.
 * <p>
 * Failures, by exception and Reason (values of the SDK model):
 * <ul>
 *   <li>ThrottlingException, InternalServerException, another 5xx or no connection: TRANSIENT;</li>
 *   <li>ConflictException (DESTINATION_PHONE_NUMBER_NOT_VERIFIED in the sandbox, DESTINATION_PHONE_NUMBER_OPTED_OUT),
 *       ValidationException (DESTINATION_COUNTRY_BLOCKED, INVALID_PARAMETER, PRICE_OVER_THRESHOLD...),
 *       ServiceQuotaExceededException (MONTHLY_SPEND_LIMIT_REACHED_FOR_TEXT), AccessDeniedException,
 *       ResourceNotFoundException or another 4xx: PERMANENT;</li>
 *   <li>a timeout once the request was sent, or any other client failure: UNKNOWN (SendTextMessage has no
 *       idempotency key, so a retry could send the SMS twice).</li>
 * </ul>
 * Only the exception and its Reason are kept and logged: the message of AWS may quote the number.
 */
public class AwsSmsSender implements SmsSender, AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(AwsSmsSender.class);
    /** Range of TimeToLive in SendTextMessage, in seconds. */
    static final long MIN_TTL_SECONDS = 5;
    static final long MAX_TTL_SECONDS = 259_200;

    private final PinpointSmsVoiceV2Client client;
    private final String maxPrice;

    public AwsSmsSender(PinpointSmsVoiceV2Client client, String maxPrice) {
        this.client = client;
        this.maxPrice = maxPrice == null || maxPrice.isBlank() ? null : maxPrice.trim();
    }

    @Override
    public String send(SmsMessage message) {
        SendTextMessageRequest request = SendTextMessageRequest.builder()
                .destinationPhoneNumber(message.to())
                .messageBody(message.text())
                .messageType(MessageType.TRANSACTIONAL)
                .timeToLive((int) Math.clamp(message.timeToLive().toSeconds(), MIN_TTL_SECONDS, MAX_TTL_SECONDS))
                .maxPrice(maxPrice)
                .build();
        try {
            return client.sendTextMessage(request).messageId();
        } catch (ThrottlingException | InternalServerException retryable) {
            throw new SmsSendException(Outcome.TRANSIENT, name(retryable), retryable);
        } catch (ServiceQuotaExceededException quota) {
            if (quota.reason() == ServiceQuotaExceededExceptionReason.MONTHLY_SPEND_LIMIT_REACHED_FOR_TEXT) {
                LOGGER.warn("AWS End User Messaging SMS: the monthly spend limit for SMS was reached; no SMS is sent "
                        + "until it is raised or the month ends");
            }
            throw new SmsSendException(Outcome.PERMANENT, name(quota) + ":" + quota.reasonAsString(), quota);
        } catch (AccessDeniedException denied) {
            LOGGER.warn("AWS End User Messaging SMS denied SendTextMessage ({}): check the IAM permission "
                    + "sms-voice:SendTextMessage and the state of the account", denied.reasonAsString());
            throw new SmsSendException(Outcome.PERMANENT, name(denied) + ":" + denied.reasonAsString(), denied);
        } catch (ConflictException conflict) {
            throw new SmsSendException(Outcome.PERMANENT, name(conflict) + ":" + conflict.reasonAsString(), conflict);
        } catch (ValidationException invalid) {
            throw new SmsSendException(Outcome.PERMANENT, name(invalid) + ":" + invalid.reasonAsString(), invalid);
        } catch (ResourceNotFoundException notFound) {
            throw new SmsSendException(Outcome.PERMANENT, name(notFound), notFound);
        } catch (PinpointSmsVoiceV2Exception other) {
            Outcome outcome = other.statusCode() >= 500 ? Outcome.TRANSIENT : Outcome.PERMANENT;
            throw new SmsSendException(outcome, "AWS answered " + other.statusCode(), other);
        } catch (ApiCallTimeoutException | ApiCallAttemptTimeoutException timeout) {
            throw new SmsSendException(Outcome.UNKNOWN, "AWS did not answer in time", timeout);
        } catch (SdkClientException failure) {
            if (hasCause(failure, ConnectException.class) || hasCause(failure, UnknownHostException.class)) {
                throw new SmsSendException(Outcome.TRANSIENT, "AWS not reachable", failure);
            }
            throw new SmsSendException(Outcome.UNKNOWN, "AWS client failure", failure);
        }
    }

    /** Spring calls it when the context closes (inferred destroy method of the bean). */
    @Override
    public void close() {
        client.close();
    }

    private static String name(Exception exception) {
        return exception.getClass().getSimpleName();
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
