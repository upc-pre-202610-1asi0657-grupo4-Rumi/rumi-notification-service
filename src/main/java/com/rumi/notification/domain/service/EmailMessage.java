package com.rumi.notification.domain.service;

import java.util.Objects;

/**
 * An email to send through {@link EmailSender}. {@code idempotencyKey} identifies the email (for example
 * {@code alert:<alert id>:<user id>}): the same key is never delivered twice. {@link #toString()} masks the
 * recipient and leaves out the bodies, so a message can never put an address or a link in a log.
 */
public record EmailMessage(String to, String subject, String htmlBody, String textBody, String idempotencyKey) {

    public EmailMessage {
        requireText(to, "Recipient");
        requireText(subject, "Subject");
        requireText(htmlBody, "HTML body");
        requireText(textBody, "Text body");
        requireText(idempotencyKey, "Idempotency key");
    }

    /** The recipient as it may appear in a log: {@code a***@rumi.pe}. */
    public String maskedRecipient() {
        return mask(to);
    }

    public static String mask(String address) {
        int at = address == null ? -1 : address.indexOf('@');
        if (at < 1) {
            return "***";
        }
        return address.charAt(0) + "***" + address.substring(at);
    }

    @Override
    public String toString() {
        return "EmailMessage[to=" + maskedRecipient() + ", idempotencyKey=" + idempotencyKey + "]";
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name + " is required");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
