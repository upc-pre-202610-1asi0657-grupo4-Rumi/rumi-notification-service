package com.rumi.notification.infrastructure.dispatch;

import com.rumi.notification.application.AlertDispatchService;
import com.rumi.notification.domain.model.DispatchChannel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs the email dispatcher every rumi.alerts.dispatch.interval with batches of rumi.alerts.dispatch.batch-size.
 * Off with rumi.alerts.dispatch.enabled=false.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "rumi.alerts.dispatch.enabled", havingValue = "true", matchIfMissing = true)
public class EmailDispatchScheduler {

    private final AlertDispatchService dispatchService;
    private final int batchSize;

    public EmailDispatchScheduler(AlertDispatchService dispatchService, AlertProperties properties) {
        this.dispatchService = dispatchService;
        this.batchSize = properties.dispatch().batchSize();
    }

    @Scheduled(fixedDelayString = "${rumi.alerts.dispatch.interval:PT1S}")
    public void dispatchDueEmails() {
        dispatchService.dispatchBatch(DispatchChannel.EMAIL, batchSize);
    }
}
