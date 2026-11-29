package com.rumi.notification.application;

import com.rumi.notification.domain.model.AlertDispatch;
import com.rumi.notification.domain.model.DispatchChannel;
import com.rumi.notification.domain.model.DispatchStatus;
import com.rumi.notification.domain.repository.AlertDispatchRepository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

final class InMemoryAlertDispatchRepository implements AlertDispatchRepository {

    final List<AlertDispatch> dispatches = new ArrayList<>();

    @Override
    public void addAll(List<AlertDispatch> added) {
        for (AlertDispatch dispatch : added) {
            boolean duplicate = dispatches.stream().anyMatch(existing -> existing.getAlertId()
                    .equals(dispatch.getAlertId()) && existing.getUserId().equals(dispatch.getUserId())
                    && existing.getChannel() == dispatch.getChannel()
                    && java.util.Objects.equals(existing.getDeviceId(), dispatch.getDeviceId()));
            if (duplicate) {
                throw new IllegalStateException("Duplicate dispatch " + dispatch.idempotencyKey());
            }
            dispatches.add(dispatch);
        }
    }

    @Override
    public List<AlertDispatch> lockNextDue(DispatchChannel channel, Instant now, int limit) {
        return dispatches.stream()
                .filter(dispatch -> dispatch.getChannel() == channel)
                .filter(dispatch -> dispatch.getStatus() == DispatchStatus.PENDING
                        && !dispatch.getNextAttemptAt().isAfter(now))
                .sorted(Comparator.comparing(AlertDispatch::getCreatedAt))
                .limit(limit)
                .toList();
    }

    @Override
    public void update(AlertDispatch dispatch) {
        // The list holds the same instances the dispatcher changes.
    }

    @Override
    public List<AlertDispatch> findByAlertId(UUID alertId) {
        return dispatches.stream().filter(dispatch -> dispatch.getAlertId().equals(alertId)).toList();
    }
}
