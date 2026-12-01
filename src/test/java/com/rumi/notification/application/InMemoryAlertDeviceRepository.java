package com.rumi.notification.application;

import com.rumi.notification.domain.model.AlertDevice;
import com.rumi.notification.domain.repository.AlertDeviceRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

final class InMemoryAlertDeviceRepository implements AlertDeviceRepository {

    final List<AlertDevice> devices = new ArrayList<>();

    @Override
    public void replaceForUser(UUID userId, List<IncomingDevice> incoming) {
        List<String> listed = incoming.stream().map(IncomingDevice::token).toList();
        devices.removeIf(device -> device.userId().equals(userId) && !listed.contains(device.token()));
        for (IncomingDevice device : incoming) {
            Optional<AlertDevice> stored = devices.stream()
                    .filter(existing -> existing.token().equals(device.token())).findFirst();
            if (stored.isEmpty()) {
                devices.add(new AlertDevice(UUID.randomUUID(), userId, device.token(), device.platform(),
                        device.updatedAt()));
            } else if (!device.updatedAt().isBefore(stored.get().updatedAt())) {
                devices.set(devices.indexOf(stored.get()), new AlertDevice(stored.get().id(), userId, device.token(),
                        device.platform(), device.updatedAt()));
            }
        }
    }

    @Override
    public List<AlertDevice> findByUserId(UUID userId) {
        return devices.stream().filter(device -> device.userId().equals(userId)).toList();
    }

    @Override
    public Optional<AlertDevice> findById(UUID deviceId) {
        return devices.stream().filter(device -> device.id().equals(deviceId)).findFirst();
    }

    @Override
    public void delete(UUID deviceId) {
        devices.removeIf(device -> device.id().equals(deviceId));
    }
}
