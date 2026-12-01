package com.rumi.notification.domain.model;

/**
 * A platform SMS cannot be sent in its current state (409): the preview expired, was already sent, belongs to another
 * member of the staff, or there is nobody to send it to.
 */
public class PlatformSmsStateException extends RuntimeException {

    public PlatformSmsStateException(String message) {
        super(message);
    }
}
