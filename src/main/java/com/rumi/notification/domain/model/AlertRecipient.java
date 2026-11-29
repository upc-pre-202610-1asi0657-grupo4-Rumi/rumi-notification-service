package com.rumi.notification.domain.model;

import com.rumi.notification.domain.service.EmailMessage;

import java.util.Objects;
import java.util.UUID;

/**
 * A member of a building (resident or administrator) who gets the alert emails of that building. IAM is the source
 * (AlertContactChanged); Notification keeps only these three fields, and uses the email only to send alerts
 * (Ley 29733). {@link #toString()} masks the address.
 */
public record AlertRecipient(UUID userId, UUID buildingId, String email) {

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
    }

    @Override
    public String toString() {
        return "AlertRecipient[userId=" + userId + ", buildingId=" + buildingId + ", email="
                + EmailMessage.mask(email) + "]";
    }
}
