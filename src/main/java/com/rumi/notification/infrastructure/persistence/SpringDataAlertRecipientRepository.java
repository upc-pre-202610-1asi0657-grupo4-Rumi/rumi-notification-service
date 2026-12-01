package com.rumi.notification.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface SpringDataAlertRecipientRepository
        extends JpaRepository<AlertRecipientJpaEntity, AlertRecipientJpaEntity.Key> {

    List<AlertRecipientJpaEntity> findByBuildingIdOrderByUserIdAsc(UUID buildingId);

    List<AlertRecipientJpaEntity> findByPhoneIsNotNullOrderByUserIdAscBuildingIdAsc();

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM AlertRecipientJpaEntity r WHERE r.userId = :userId")
    int deleteByUserId(@Param("userId") UUID userId);
}
