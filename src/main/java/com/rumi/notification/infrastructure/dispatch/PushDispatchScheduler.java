package com.rumi.notification.infrastructure.dispatch;

import com.rumi.notification.application.AlertDispatchService;
import com.rumi.notification.domain.model.DispatchChannel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs the push dispatcher every rumi.alerts.dispatch.push.interval (500 ms) with batches of
 * rumi.alerts.dispatch.push.batch-size (100), apart from the email dispatcher: emails waiting never delay a push,
 * which is the fast channel of QA-01. The scheduler has two threads (spring.task.scheduling.pool.size) so that a
 * slow email run cannot hold a push run either. Off with rumi.alerts.dispatch.push.enabled=false.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "rumi.alerts.dispatch.push.enabled", havingValue = "true", matchIfMissing = true)
public class PushDispatchScheduler {

    private final AlertDispatchService dispatchService;
    private final int batchSize;

    public PushDispatchScheduler(AlertDispatchService dispatchService, AlertProperties properties) {
        this.dispatchService = dispatchService;
        this.batchSize = properties.dispatch().push().batchSize();
    }

    @Scheduled(fixedDelayString = "${rumi.alerts.dispatch.push.interval:PT0.5S}")
    public void dispatchDuePushes() {
        dispatchService.dispatchBatch(DispatchChannel.PUSH, batchSize);
    }
}
