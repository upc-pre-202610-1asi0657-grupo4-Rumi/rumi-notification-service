package com.rumi.notification.infrastructure.messaging.rabbitmq;

import com.rumi.notification.domain.event.AlertAcknowledged;
import com.rumi.notification.domain.event.AlertResolved;
import com.rumi.notification.domain.event.PlatformSmsSent;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.retry.RejectAndDontRequeueRecoverer;
import org.springframework.boot.autoconfigure.amqp.SimpleRabbitListenerContainerFactoryConfigurer;
import org.springframework.boot.autoconfigure.amqp.RabbitTemplateCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The exchange where Notification publishes its events (T10b), and its queue for SeismicEventReported. Notification
 * declares no queues on its own exchange: each consumer declares and binds its own. The queue of SeismicEventReported
 * has its own listener container: a failure is retried 3 times before going to the dead letter queue, and a single
 * consumer applies the announcements in order.
 */
@Configuration
public class NotificationEventsConfiguration {

    public static final String EVENTS_EXCHANGE = "rumi.notification.events";
    public static final String ALERT_ACKNOWLEDGED_ROUTING_KEY = "notification.alert.acknowledged";
    public static final String ALERT_RESOLVED_ROUTING_KEY = "notification.alert.resolved";
    /** A platform SMS was sent (T10e); IAM writes it in the audit log of the platform. */
    public static final String PLATFORM_SMS_SENT_ROUTING_KEY = "notification.platform.sms-sent";

    public static final String SEISMIC_EXCHANGE = NotificationMessagingConfiguration.EXCHANGE;
    public static final String SEISMIC_EVENT_REPORTED_ROUTING_KEY = "seismic-correlation.event.reported";
    public static final String SEISMIC_EVENT_REPORTED_QUEUE = "rumi.notification.seismic-event-reported";
    public static final String SEISMIC_EVENT_REPORTED_DLQ = SEISMIC_EVENT_REPORTED_QUEUE + ".dlq";
    static final String CONTAINER_FACTORY = "seismicEventReportedListenerContainerFactory";

    static String routingKeyFor(String eventType) {
        if (AlertAcknowledged.EVENT_TYPE.equals(eventType)) {
            return ALERT_ACKNOWLEDGED_ROUTING_KEY;
        }
        if (AlertResolved.EVENT_TYPE.equals(eventType)) {
            return ALERT_RESOLVED_ROUTING_KEY;
        }
        if (PlatformSmsSent.EVENT_TYPE.equals(eventType)) {
            return PLATFORM_SMS_SENT_ROUTING_KEY;
        }
        throw new IllegalArgumentException("No routing key for event type " + eventType);
    }

    @Bean
    public TopicExchange notificationEventsExchange() {
        return new TopicExchange(EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public Queue seismicEventReportedQueue() {
        return QueueBuilder.durable(SEISMIC_EVENT_REPORTED_QUEUE)
                .deadLetterExchange("")
                .deadLetterRoutingKey(SEISMIC_EVENT_REPORTED_DLQ)
                .build();
    }

    @Bean
    public Queue seismicEventReportedDeadLetterQueue() {
        return QueueBuilder.durable(SEISMIC_EVENT_REPORTED_DLQ).build();
    }

    @Bean
    public Binding seismicEventReportedBinding(Queue seismicEventReportedQueue,
                                               TopicExchange notificationCorrelatedSeismicEventExchange) {
        return BindingBuilder.bind(seismicEventReportedQueue).to(notificationCorrelatedSeismicEventExchange)
                .with(SEISMIC_EVENT_REPORTED_ROUTING_KEY);
    }

    @Bean(name = CONTAINER_FACTORY)
    public SimpleRabbitListenerContainerFactory seismicEventReportedListenerContainerFactory(
            SimpleRabbitListenerContainerFactoryConfigurer configurer, ConnectionFactory connectionFactory) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        configurer.configure(factory, connectionFactory);
        factory.setConcurrentConsumers(1);
        factory.setMaxConcurrentConsumers(1);
        factory.setDefaultRequeueRejected(false);
        factory.setAdviceChain(RetryInterceptorBuilder.stateless()
                .maxAttempts(3)
                .backOffOptions(1000, 2.0, 2000)
                .recoverer(new RejectAndDontRequeueRecoverer())
                .build());
        return factory;
    }

    /**
     * The outbox relay publishes on a connection of its own, apart from the listeners (Spring AMQP recommendation):
     * flow control of the broker on the publisher never stalls the consumers.
     */
    @Bean
    public RabbitTemplateCustomizer publisherConnection() {
        return template -> template.setUsePublisherConnection(true);
    }
}
