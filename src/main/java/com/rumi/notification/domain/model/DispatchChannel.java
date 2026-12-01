package com.rumi.notification.domain.model;

/**
 * How a dispatch reaches the user.
 */
public enum DispatchChannel {
    /** One email per member of the building (backup channel). */
    EMAIL,
    /** One push notification per device of each member (Firebase Cloud Messaging; the fast channel of QA-01). */
    PUSH,
    /** One SMS per member with an alert phone, only for CRITICAL alerts (each SMS costs). */
    SMS
}
