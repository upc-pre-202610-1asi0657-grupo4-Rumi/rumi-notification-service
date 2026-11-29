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

    /** Transaction-level advisory lock of the SMS budget; released when the transaction ends. */
    @Query(value = "SELECT 1 FROM (SELECT pg_advisory_xact_lock(:key)) AS budget", nativeQuery = true)
    Integer lockSmsBudget(@Param("key") long key);

    /**
     * SMS sent, or maybe sent (UNKNOWN), since {@code since}. An UNKNOWN dispatch has no sent_at: its last attempt
     * was due at next_attempt_at.
     */
    @Query(value = """
            SELECT count(*) FROM alert_dispatches
            WHERE channel = 'SMS' AND status IN ('SENT', 'UNKNOWN')
              AND COALESCE(sent_at, next_attempt_at) >= :since""", nativeQuery = true)
    int countSmsSentSince(@Param("since") Instant since);
}
