package com.rumi.notification.domain.event;

import com.rumi.notification.domain.model.PlatformSmsCampaign;

import java.time.Instant;
import java.util.UUID;

/**
 * A PLATFORM_ADMIN sent a platform SMS (T10e). IAM writes it in the audit log of the platform with the reason. Ids,
 * the template and the number of recipients only: no phone and no text.
 */
public record PlatformSmsSent(UUID eventId, UUID campaignId, UUID actorId, String actorRole, String template,
                              int recipients, String reason, Instant occurredAt) {

    public static final String EVENT_TYPE = "PlatformSmsSent";
    public static final String PLATFORM_ADMIN = "PLATFORM_ADMIN";

    public static PlatformSmsSent of(PlatformSmsCampaign campaign) {
        return new PlatformSmsSent(UUID.randomUUID(), campaign.getId(), campaign.getCreatedBy(), PLATFORM_ADMIN,
                campaign.getTemplate().name(), campaign.getSentRecipients(), campaign.getReason(),
                campaign.getSentAt());
    }
}
