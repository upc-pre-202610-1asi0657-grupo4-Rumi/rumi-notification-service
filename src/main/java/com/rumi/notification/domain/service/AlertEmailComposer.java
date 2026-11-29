package com.rumi.notification.domain.service;

import com.rumi.notification.domain.model.Alert;
import com.rumi.notification.domain.model.AlertRecipient;

/**
 * Writes the email of an alert for one recipient (subject, HTML and text in Spanish, with the legal notice).
 */
public interface AlertEmailComposer {

    EmailMessage compose(Alert alert, AlertRecipient recipient, String idempotencyKey);
}
