package com.rumi.notification.infrastructure.persistence;

import com.rumi.notification.domain.model.PlatformSmsCampaign;
import com.rumi.notification.domain.repository.PlatformSmsCampaignRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JpaPlatformSmsCampaignRepository implements PlatformSmsCampaignRepository {

    private final SpringDataPlatformSmsCampaignRepository springDataRepository;

    public JpaPlatformSmsCampaignRepository(SpringDataPlatformSmsCampaignRepository springDataRepository) {
        this.springDataRepository = springDataRepository;
    }

    @Override
    public void save(PlatformSmsCampaign campaign) {
        springDataRepository.save(new PlatformSmsCampaignJpaEntity(campaign));
    }

    @Override
    public Optional<PlatformSmsCampaign> findForUpdate(UUID id) {
        return springDataRepository.findByIdForUpdate(id).map(PlatformSmsCampaignJpaEntity::toDomain);
    }

    @Override
    public int countSentSince(Instant since) {
        return Math.toIntExact(springDataRepository.sumSentRecipientsSince(PlatformSmsCampaign.Status.SENT, since));
    }
}
