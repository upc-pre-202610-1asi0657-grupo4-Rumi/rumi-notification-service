package com.rumi.notification.domain.service;

import com.rumi.notification.domain.model.Alert;

import java.time.Duration;

/**
 * Writes the SMS of an alert for one recipient. The text must fit one GSM-7 segment of 160 characters without
 * accents ({@link SmsMessage#isOneGsmSegment}), so each SMS costs one.
 */
public interface AlertSmsComposer {

    SmsMessage compose(Alert alert, String phone, String idempotencyKey, Duration timeToLive);
}
