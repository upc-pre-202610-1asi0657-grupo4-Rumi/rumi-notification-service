package com.rumi.notification.domain.model;

/**
 * The only SMS the staff of Rumi may send to the members of the buildings (T10e). The text is always written by the
 * service, never by the staff: free text would need a new consent of the recipients and is out of scope.
 */
public enum PlatformSmsTemplate {

    /** The latest earthquake reported by the IGP, as information (Rumi complements the SASPe, it is not an alert). */
    LATEST_EARTHQUAKE,
    /** A drill scheduled at a date and time (param scheduledAt). */
    DRILL_SCHEDULED,
    /** A test of the SMS channel. */
    CHANNEL_TEST
}
