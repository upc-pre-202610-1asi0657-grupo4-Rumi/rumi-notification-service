package com.rumi.notification.domain.model;

import com.rumi.notification.domain.service.EmailMessage;
import com.rumi.notification.domain.service.SmsMessage;

import java.util.Objects;
import java.util.UUID;

/**
 * A member of a building (resident or administrator) who gets the alerts of that building. IAM is the source
 * (AlertContactChanged); Notification keeps only these fields, and uses the email and the phone only to send alerts
 * (Ley 29733). {@code phone} is the Peruvian mobile for the SMS of CRITICAL alerts, present only while the user
 * consents to them; null otherwise. {@link #toString()} masks the address and the phone.
 */
public record AlertRecipient(UUID userId, UUID buildingId, String email, String phone) {

    public static final int MAX_EMAIL_LENGTH = 254;

    public AlertRecipient {
        Objects.requireNonNull(userId, "User id is required");
        Objects.requireNonNull(buildingId, "Building id is required");
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }
        email = email.trim();
        if (email.length() > MAX_EMAIL_LENGTH || email.indexOf('@') < 1) {
            throw new IllegalArgumentException("Email is not a valid address");
        }
        if (phone != null && !SmsMessage.isPeruvianMobile(phone)) {
            throw new IllegalArgumentException("Phone is not a Peruvian mobile number in E.164");
        }
    }

    /** A member without an alert phone: it gets no SMS. */
    public AlertRecipient(UUID userId, UUID buildingId, String email) {
        this(userId, buildingId, email, null);
    }

    public boolean hasPhone() {
        return phone != null;
    }

    @Override
    public String toString() {
        return "AlertRecipient[userId=" + userId + ", buildingId=" + buildingId + ", email="
                + EmailMessage.mask(email) + ", phone=" + (phone == null ? null : SmsMessage.mask(phone)) + "]";
    }
}
