package com.rumi.notification.infrastructure.sms;

import com.rumi.notification.domain.service.SmsSender;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the SmsSender chosen by rumi.sms.provider: fake by default, also when SMS_PROVIDER is empty. An unknown
 * provider does not start, so a typo never leaves the demo silently without SMS.
 */
@Configuration
@EnableConfigurationProperties(SmsProperties.class)
public class SmsConfiguration {

    @Bean
    public SmsSender smsSender(SmsProperties properties) {
        return switch (properties.provider()) {
            case "fake" -> new FakeSmsSender();
            default -> throw new IllegalStateException(
                    "Unknown rumi.sms.provider '" + properties.provider() + "'; expected fake");
        };
    }
}
