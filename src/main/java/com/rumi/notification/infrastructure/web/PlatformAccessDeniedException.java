package com.rumi.notification.infrastructure.web;

/**
 * The user is not a PLATFORM_ADMIN (403): only the staff of Rumi with that role sends platform SMS.
 */
public class PlatformAccessDeniedException extends RuntimeException {

    public PlatformAccessDeniedException(String message) {
        super(message);
    }
}
