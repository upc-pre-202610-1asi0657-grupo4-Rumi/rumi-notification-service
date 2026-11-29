package com.rumi.notification.domain.service;

/**
 * Port to the provider that delivers push notifications. rumi.push.provider selects the adapter: fake (default,
 * nothing leaves the process) or fcm (Firebase Cloud Messaging HTTP v1). An adapter makes one attempt for one
 * device; retries and idempotency belong to the caller (the alert dispatches).
 */
public interface PushGatewayClient {

    /**
     * Sends the message once.
     *
     * @return the id the provider gave to the message
     * @throws PushSendException when the provider did not take the message
     */
    String send(PushMessage message);
}
