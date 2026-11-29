package com.rumi.notification.infrastructure.messaging.rabbitmq;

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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Queue of Notification on the exchange of IAM. The exchange is declared here too, with the same parameters as in
 * rumi-iam-service (topic, durable), so that the services can start in any order. A message that cannot be applied
 * goes to the dead letter queue, which keeps it at most 7 days (x-message-ttl): it may carry an email (Ley 29733).
 * <p>
 * Its own listener container: a failure is retried 3 times (1 s, 2 s) before going to the dead letter queue. The
 * other listeners of the service keep the default container.
 */
@Configuration
public class AlertContactMessagingConfiguration {

    public static final String IAM_EXCHANGE = "rumi.iam.events";
    public static final String ALERT_CONTACT_CHANGED_ROUTING_KEY = "iam.alert-contact.changed";
    public static final String ALERT_CONTACT_CHANGED_QUEUE = "rumi.notification.alert-contact-changed";
    public static final String ALERT_CONTACT_CHANGED_DLQ = ALERT_CONTACT_CHANGED_QUEUE + ".dlq";
    public static final Duration DEAD_LETTER_TTL = Duration.ofDays(7);
    static final String CONTAINER_FACTORY = "alertContactListenerContainerFactory";

    @Bean
    public TopicExchange iamEventsExchange() {
        return new TopicExchange(IAM_EXCHANGE, true, false);
    }

    @Bean
    public Queue alertContactChangedQueue() {
        return QueueBuilder.durable(ALERT_CONTACT_CHANGED_QUEUE)
                .deadLetterExchange("")
                .deadLetterRoutingKey(ALERT_CONTACT_CHANGED_DLQ)
                .build();
    }

    @Bean
    public Queue alertContactChangedDeadLetterQueue() {
        return QueueBuilder.durable(ALERT_CONTACT_CHANGED_DLQ).ttl((int) DEAD_LETTER_TTL.toMillis()).build();
    }

    @Bean
    public Binding alertContactChangedBinding(Queue alertContactChangedQueue, TopicExchange iamEventsExchange) {
        return BindingBuilder.bind(alertContactChangedQueue).to(iamEventsExchange)
                .with(ALERT_CONTACT_CHANGED_ROUTING_KEY);
    }

    @Bean(name = CONTAINER_FACTORY)
    public SimpleRabbitListenerContainerFactory alertContactListenerContainerFactory(
            SimpleRabbitListenerContainerFactoryConfigurer configurer, ConnectionFactory connectionFactory) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        configurer.configure(factory, connectionFactory);
        factory.setDefaultRequeueRejected(false);
        factory.setAdviceChain(RetryInterceptorBuilder.stateless()
                .maxAttempts(3)
                .backOffOptions(1000, 2.0, 2000)
                .recoverer(new RejectAndDontRequeueRecoverer())
                .build());
        return factory;
    }
}
