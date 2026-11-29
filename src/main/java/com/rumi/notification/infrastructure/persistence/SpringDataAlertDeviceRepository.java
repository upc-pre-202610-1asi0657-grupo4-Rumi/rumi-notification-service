package com.rumi.notification.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataAlertDeviceRepository extends JpaRepository<AlertDeviceJpaEntity, UUID> {

    Optional<AlertDeviceJpaEntity> findByToken(String token);

    List<AlertDeviceJpaEntity> findByUserIdOrderByUpdatedAtAscIdAsc(UUID userId);
}
