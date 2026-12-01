package com.rumi.notification.infrastructure.persistence;

import com.rumi.notification.domain.model.PlatformSmsCampaign;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataPlatformSmsCampaignRepository extends JpaRepository<PlatformSmsCampaignJpaEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM PlatformSmsCampaignJpaEntity c WHERE c.id = :id")
    Optional<PlatformSmsCampaignJpaEntity> findByIdForUpdate(@Param("id") UUID id);

    @Query("SELECT COALESCE(SUM(c.sentRecipients), 0L) FROM PlatformSmsCampaignJpaEntity c "
            + "WHERE c.status = :status AND c.sentAt >= :since")
    long sumSentRecipientsSince(@Param("status") PlatformSmsCampaign.Status status, @Param("since") Instant since);
}
