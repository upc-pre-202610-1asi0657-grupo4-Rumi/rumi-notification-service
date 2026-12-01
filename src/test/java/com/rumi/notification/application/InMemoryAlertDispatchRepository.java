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
    /** SMS the database would count as sent before the dispatches of this repository (other alerts). */
    int smsSentEarlier;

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
    public int lockSmsBudgetAndCountSentSince(Instant since) {
        return smsSentEarlier + (int) dispatches.stream()
                .filter(dispatch -> dispatch.getChannel() == DispatchChannel.SMS)
                .filter(dispatch -> dispatch.getStatus() == DispatchStatus.SENT
                        || dispatch.getStatus() == DispatchStatus.UNKNOWN)
                .filter(dispatch -> !(dispatch.getSentAt() != null ? dispatch.getSentAt()
                        : dispatch.getNextAttemptAt()).isBefore(since))
                .count();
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
