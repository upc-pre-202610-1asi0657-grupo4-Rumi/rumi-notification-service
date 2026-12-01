package com.rumi.notification.domain.repository;

import com.rumi.notification.domain.model.PlatformSmsCampaign;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Previews and sends of the platform SMS (T10e).
 */
public interface PlatformSmsCampaignRepository {

    void save(PlatformSmsCampaign campaign);

    /** The campaign, locked until the end of the transaction, so two confirmations never send it twice. */
    Optional<PlatformSmsCampaign> findForUpdate(UUID id);

    /** How many platform SMS were sent since {@code since}, across every campaign (for the cap per hour). */
    int countSentSince(Instant since);
}
