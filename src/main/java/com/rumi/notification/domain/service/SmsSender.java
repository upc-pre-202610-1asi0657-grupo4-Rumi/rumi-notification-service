package com.rumi.notification.domain.service;

/**
 * Port to the provider that delivers SMS. rumi.sms.provider selects the adapter: fake (default, sends nothing) or aws
 * (AWS End User Messaging SMS). An adapter makes one attempt; retries, idempotency and the caps on cost belong to the
 * caller (AlertSmsDispatchService and the alert_dispatches table).
 */
public interface SmsSender {

    /**
     * Sends the message once.
     *
     * @return the id the provider gave to the message
     * @throws SmsSendException when the provider did not take the message, saying whether retrying can help
     */
    String send(SmsMessage message);
}
