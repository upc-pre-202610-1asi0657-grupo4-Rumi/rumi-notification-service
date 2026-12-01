package com.rumi.notification.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface SpringDataLatestReportedEarthquakeRepository
        extends JpaRepository<LatestReportedEarthquakeJpaEntity, Short> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM LatestReportedEarthquakeJpaEntity e WHERE e.id = 1")
    Optional<LatestReportedEarthquakeJpaEntity> findSingleRowForUpdate();
}
