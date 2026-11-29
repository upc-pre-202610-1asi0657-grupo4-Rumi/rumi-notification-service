package com.rumi.notification.infrastructure.dispatch;

import com.rumi.notification.application.AlertSmsDispatchService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs the SMS dispatcher every rumi.alerts.dispatch.sms.interval (1 s) with batches of
 * rumi.alerts.dispatch.sms.batch-size (20), apart from the email and push dispatchers, so that neither waits for the
 * other. The scheduler has a thread per dispatcher (spring.task.scheduling.pool.size). Off with
 * rumi.alerts.dispatch.sms.enabled=false.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "rumi.alerts.dispatch.sms.enabled", havingValue = "true", matchIfMissing = true)
public class SmsDispatchScheduler {

    private final AlertSmsDispatchService dispatchService;
    private final int batchSize;

    public SmsDispatchScheduler(AlertSmsDispatchService dispatchService, AlertProperties properties) {
        this.dispatchService = dispatchService;
        this.batchSize = properties.dispatch().sms().batchSize();
    }

    @Scheduled(fixedDelayString = "${rumi.alerts.dispatch.sms.interval:PT1S}")
    public void dispatchDueSms() {
        dispatchService.dispatchBatch(batchSize);
    }
}
