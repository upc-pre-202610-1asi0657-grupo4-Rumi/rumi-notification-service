package com.rumi.notification.infrastructure.persistence;

import com.rumi.notification.domain.model.AlertDevice;
import com.rumi.notification.domain.repository.AlertDeviceRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Repository
public class JpaAlertDeviceRepository implements AlertDeviceRepository {

    private final SpringDataAlertDeviceRepository springDataRepository;

    public JpaAlertDeviceRepository(SpringDataAlertDeviceRepository springDataRepository) {
        this.springDataRepository = springDataRepository;
    }

    @Override
    public void replaceForUser(UUID userId, List<IncomingDevice> devices) {
        Set<String> listed = devices.stream().map(IncomingDevice::token).collect(Collectors.toSet());
        springDataRepository.findByUserIdOrderByUpdatedAtAscIdAsc(userId).stream()
                .filter(stored -> !listed.contains(stored.getToken()))
                .forEach(springDataRepository::delete);
        springDataRepository.flush();
        for (IncomingDevice device : devices) {
            Optional<AlertDeviceJpaEntity> stored = springDataRepository.findByToken(device.token());
            if (stored.isEmpty()) {
                springDataRepository.saveAndFlush(new AlertDeviceJpaEntity(
                        UUID.randomUUID(), userId, device.token(), device.platform(), device.updatedAt()));
            } else if (!device.updatedAt().isBefore(stored.get().getUpdatedAt())) {
                stored.get().assignTo(userId, device.platform(), device.updatedAt());
            }
        }
    }

    @Override
    public List<AlertDevice> findByUserId(UUID userId) {
        return springDataRepository.findByUserIdOrderByUpdatedAtAscIdAsc(userId).stream()
                .map(this::toDomain)
                .toList();
    }

    @Override
    public Optional<AlertDevice> findById(UUID deviceId) {
        return springDataRepository.findById(deviceId).map(this::toDomain);
    }

    @Override
    public void delete(UUID deviceId) {
        springDataRepository.deleteById(deviceId);
    }

    private AlertDevice toDomain(AlertDeviceJpaEntity entity) {
        return new AlertDevice(entity.getId(), entity.getUserId(), entity.getToken(), entity.getPlatform(),
                entity.getUpdatedAt());
    }
}
