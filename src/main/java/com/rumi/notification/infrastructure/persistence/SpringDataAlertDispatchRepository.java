package com.rumi.notification.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface SpringDataAlertDispatchRepository extends JpaRepository<AlertDispatchJpaEntity, UUID> {

    /**
     * Locks the next due PENDING dispatches. SKIP LOCKED makes dispatchers running in parallel (several instances
     * of the service) take different rows instead of waiting for each other or sending the same email twice.
     */
    @Query(value = """
            SELECT * FROM alert_dispatches
            WHERE status = 'PENDING' AND channel = :channel AND next_attempt_at <= :now
            ORDER BY created_at, id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED""", nativeQuery = true)
    List<AlertDispatchJpaEntity> lockNextDue(@Param("channel") String channel, @Param("now") Instant now,
                                             @Param("limit") int limit);

    List<AlertDispatchJpaEntity> findByAlertIdOrderByUserIdAsc(UUID alertId);
}
