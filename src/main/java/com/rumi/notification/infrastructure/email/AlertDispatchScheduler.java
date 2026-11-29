package com.rumi.notification.infrastructure.email;

import com.rumi.notification.application.AlertDispatchService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs the dispatcher every rumi.alerts.dispatch.interval with batches of rumi.alerts.dispatch.batch-size. Off with
 * rumi.alerts.dispatch.enabled=false.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "rumi.alerts.dispatch.enabled", havingValue = "true", matchIfMissing = true)
public class AlertDispatchScheduler {

    private final AlertDispatchService dispatchService;
    private final int batchSize;

    public AlertDispatchScheduler(AlertDispatchService dispatchService, AlertEmailProperties properties) {
        this.dispatchService = dispatchService;
        this.batchSize = properties.dispatch().batchSize();
    }

    @Scheduled(fixedDelayString = "${rumi.alerts.dispatch.interval:PT1S}")
    public void dispatchDueAlerts() {
        dispatchService.dispatchBatch(batchSize);
    }
}
