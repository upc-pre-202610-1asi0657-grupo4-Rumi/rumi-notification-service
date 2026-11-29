package com.rumi.notification.domain.model;

/**
 * Where a dispatch is. PENDING is the only state the dispatcher picks; the others are final.
 */
public enum DispatchStatus {
    /** Waiting for its next attempt. */
    PENDING,
    /** The provider took the message. */
    SENT,
    /** The provider refused it for good, or every attempt failed. */
    FAILED,
    /** The provider may have taken it (timeout after sending); not retried so that it never goes twice. */
    UNKNOWN,
    /** Not sent: the recipient left the building or the alert was too old to be useful. */
    SKIPPED
}
