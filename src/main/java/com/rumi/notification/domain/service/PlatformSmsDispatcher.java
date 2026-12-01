package com.rumi.notification.domain.service;

import com.rumi.notification.domain.model.AlertRecipient;

import java.util.List;
import java.util.UUID;

/**
 * Port that delivers a platform SMS (T10e) to its recipients through {@link SmsSender}, after the transaction that
 * recorded the send commits (nothing leaves if it rolls back). Each SMS has the key
 * {@code platform-sms:<campaignId>:<userId>}.
 */
public interface PlatformSmsDispatcher {

    void dispatch(UUID campaignId, String text, List<AlertRecipient> recipients);
}
