package com.rumi.notification.application;

/**
 * The platform SMS of the last hour would exceed the cap (429): the send is refused, nothing is sent.
 */
public class PlatformSmsRateLimitException extends RuntimeException {

    public PlatformSmsRateLimitException(String message) {
        super(message);
    }
}
