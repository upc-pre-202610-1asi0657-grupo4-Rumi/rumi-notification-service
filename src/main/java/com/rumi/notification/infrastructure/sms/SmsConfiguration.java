package com.rumi.notification.infrastructure.sms;

import com.rumi.notification.domain.service.SmsSender;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.awscore.retry.AwsRetryStrategy;
import software.amazon.awssdk.http.apache.ApacheHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.pinpointsmsvoicev2.PinpointSmsVoiceV2Client;

/**
 * Wires the SmsSender chosen by rumi.sms.provider: fake by default, also when SMS_PROVIDER is empty, or aws (AWS End
 * User Messaging SMS). An unknown provider does not start, so a typo never leaves the demo silently without SMS.
 */
@Configuration
@EnableConfigurationProperties(SmsProperties.class)
public class SmsConfiguration {

    @Bean
    public SmsSender smsSender(SmsProperties properties) {
        return switch (properties.provider()) {
            case "fake" -> new FakeSmsSender();
            case "aws" -> new AwsSmsSender(client(properties.aws()), properties.aws().maxPrice());
            default -> throw new IllegalStateException(
                    "Unknown rumi.sms.provider '" + properties.provider() + "'; expected fake or aws");
        };
    }

    /**
     * Credentials come from the default AWS chain (AWS_ACCESS_KEY_ID/AWS_SECRET_ACCESS_KEY, a profile, or the role of
     * the EC2 instance); they are resolved on the first SMS, not at startup. SDK retries are off: the SMS dispatcher
     * decides what to retry, so the SDK never sends the same SMS twice behind its back.
     */
    static PinpointSmsVoiceV2Client client(SmsProperties.Aws aws) {
        return PinpointSmsVoiceV2Client.builder()
                .region(Region.of(aws.region()))
                .credentialsProvider(DefaultCredentialsProvider.builder().build())
                .httpClientBuilder(ApacheHttpClient.builder().connectionTimeout(aws.connectTimeout()))
                .overrideConfiguration(override -> override
                        .apiCallTimeout(aws.apiCallTimeout())
                        .apiCallAttemptTimeout(aws.apiCallAttemptTimeout())
                        .retryStrategy(AwsRetryStrategy.doNotRetry()))
                .build();
    }
}
