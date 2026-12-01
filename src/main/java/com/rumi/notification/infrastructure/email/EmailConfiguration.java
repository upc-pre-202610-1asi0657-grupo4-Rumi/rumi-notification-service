package com.rumi.notification.infrastructure.email;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.awscore.retry.AwsRetryStrategy;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sesv2.SesV2Client;

import java.util.Properties;

/**
 * Wires the EmailSender chosen by rumi.email.provider (fake by default, smtp or ses). Idempotency and retries are
 * in the alert dispatches (alert_dispatches), not in the adapters.
 */
@Configuration
@EnableConfigurationProperties(EmailProperties.class)
public class EmailConfiguration {

    @Bean
    @ConditionalOnProperty(name = "rumi.email.provider", havingValue = "fake", matchIfMissing = true)
    public FakeEmailSender fakeEmailSender() {
        return new FakeEmailSender();
    }

    @Bean
    @ConditionalOnProperty(name = "rumi.email.provider", havingValue = "smtp")
    public SmtpEmailSender smtpEmailSender(EmailProperties properties) {
        EmailProperties.Smtp smtp = properties.smtp();
        JavaMailSenderImpl mailSender = new JavaMailSenderImpl();
        mailSender.setHost(smtp.host());
        mailSender.setPort(smtp.port());
        mailSender.setDefaultEncoding("UTF-8");
        Properties javaMail = new Properties();
        javaMail.put("mail.smtp.connectiontimeout", String.valueOf(smtp.connectTimeout().toMillis()));
        javaMail.put("mail.smtp.timeout", String.valueOf(smtp.readTimeout().toMillis()));
        javaMail.put("mail.smtp.writetimeout", String.valueOf(smtp.readTimeout().toMillis()));
        mailSender.setJavaMailProperties(javaMail);
        return new SmtpEmailSender(mailSender, properties.from());
    }

    /**
     * Credentials come from the default AWS chain (AWS_ACCESS_KEY_ID/AWS_SECRET_ACCESS_KEY, a profile, or the role
     * of the EC2 instance); they are resolved on the first call, not at startup. SDK retries are off:
     * the dispatch relay decides what to retry.
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(name = "rumi.email.provider", havingValue = "ses")
    public SesV2Client sesV2Client(EmailProperties properties) {
        EmailProperties.Ses ses = properties.ses();
        return SesV2Client.builder()
                .region(Region.of(ses.region()))
                .credentialsProvider(DefaultCredentialsProvider.builder().build())
                .overrideConfiguration(override -> override
                        .apiCallTimeout(ses.apiCallTimeout())
                        .apiCallAttemptTimeout(ses.apiCallAttemptTimeout())
                        .retryStrategy(AwsRetryStrategy.doNotRetry()))
                .build();
    }

    @Bean
    @ConditionalOnProperty(name = "rumi.email.provider", havingValue = "ses")
    public SesEmailSender sesEmailSender(SesV2Client client, EmailProperties properties) {
        return new SesEmailSender(client, properties.from(), properties.ses().configurationSet());
    }
}
