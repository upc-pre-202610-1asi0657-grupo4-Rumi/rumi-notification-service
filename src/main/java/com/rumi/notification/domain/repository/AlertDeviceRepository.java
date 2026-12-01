package com.rumi.notification.domain.repository;

import com.rumi.notification.domain.model.AlertDevice;
import com.rumi.notification.domain.model.DevicePlatform;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The devices that get push alerts (alert_devices), kept from the AlertContactChanged events of IAM.
 */
public interface AlertDeviceRepository {

    /** One device as IAM reports it. */
    record IncomingDevice(String token, DevicePlatform platform, Instant updatedAt) {
    }

    /**
     * Makes {@code devices} the devices of the user: a device of the user that is not listed is deleted; a listed
     * token is added, updated, or moved from another user, but only when its {@code updatedAt} is not older than the
     * one stored, so that a late event never gives a token back to its previous owner.
     */
    void replaceForUser(UUID userId, List<IncomingDevice> devices);

    List<AlertDevice> findByUserId(UUID userId);

    Optional<AlertDevice> findById(UUID deviceId);

    /** Forgets a device that the push provider rejected. */
    void delete(UUID deviceId);
}
