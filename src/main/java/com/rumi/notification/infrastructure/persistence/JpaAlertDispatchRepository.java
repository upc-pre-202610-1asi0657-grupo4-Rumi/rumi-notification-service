package com.rumi.notification.infrastructure.persistence;

import com.rumi.notification.domain.model.AlertDispatch;
import com.rumi.notification.domain.model.DispatchChannel;
import com.rumi.notification.domain.repository.AlertDispatchRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class JpaAlertDispatchRepository implements AlertDispatchRepository {

    /** Key of the advisory lock of the SMS budget ("RUMISMS" in ASCII). */
    static final long SMS_BUDGET_LOCK = 0x52554D49534D53L;

    private final SpringDataAlertDispatchRepository springDataRepository;

    public JpaAlertDispatchRepository(SpringDataAlertDispatchRepository springDataRepository) {
        this.springDataRepository = springDataRepository;
    }

    @Override
    public void addAll(List<AlertDispatch> dispatches) {
        springDataRepository.saveAll(dispatches.stream().map(dispatch -> toEntity(dispatch, true)).toList());
    }

    @Override
    public List<AlertDispatch> lockNextDue(DispatchChannel channel, Instant now, int limit) {
        return springDataRepository.lockNextDue(channel.name(), now, limit).stream().map(this::toDomain).toList();
    }

    @Override
    public int lockSmsBudgetAndCountSentSince(Instant since) {
        springDataRepository.lockSmsBudget(SMS_BUDGET_LOCK);
        return springDataRepository.countSmsSentSince(since);
    }

    @Override
    public void update(AlertDispatch dispatch) {
        springDataRepository.save(toEntity(dispatch, false));
    }

    @Override
    public List<AlertDispatch> findByAlertId(UUID alertId) {
        return springDataRepository.findByAlertIdOrderByUserIdAsc(alertId).stream().map(this::toDomain).toList();
    }

    private AlertDispatchJpaEntity toEntity(AlertDispatch dispatch, boolean isNew) {
        return new AlertDispatchJpaEntity(dispatch.getId(), dispatch.getAlertId(), dispatch.getBuildingId(),
                dispatch.getUserId(), dispatch.getChannel(), dispatch.getDeviceId(), dispatch.getStatus(),
                dispatch.getAttempts(),
                dispatch.getNextAttemptAt(), dispatch.getProviderMessageId(), dispatch.getLastError(),
                dispatch.getCreatedAt(), dispatch.getSentAt(), isNew);
    }

    private AlertDispatch toDomain(AlertDispatchJpaEntity entity) {
        return new AlertDispatch(entity.getId(), entity.getAlertId(), entity.getBuildingId(), entity.getUserId(),
                entity.getChannel(), entity.getDeviceId(), entity.getStatus(), entity.getAttempts(),
                entity.getNextAttemptAt(),
                entity.getProviderMessageId(), entity.getLastError(), entity.getCreatedAt(), entity.getSentAt());
    }
}
