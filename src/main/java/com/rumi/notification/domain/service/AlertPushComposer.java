package com.rumi.notification.domain.service;

import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertDevice;

import java.time.Duration;

/**
 * Writes the push notification of an alert for one device (short title and body in Spanish, with the SASPe notice).
 * {@code timeToLive} is how long the provider keeps trying, so that the push never arrives once it is too late.
 */
public interface AlertPushComposer {

    PushMessage compose(Alert alert, AlertDevice device, String idempotencyKey, Duration timeToLive);
}
