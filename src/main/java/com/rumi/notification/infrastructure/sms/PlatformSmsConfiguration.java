package com.rumi.notification.infrastructure.sms;

import com.rumi.notification.application.PlatformSmsPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.time.Duration;

/**
 * Limits of the platform SMS (T10e), from rumi.platform-sms (README, "SMS de la plataforma").
 */
@Configuration
public class PlatformSmsConfiguration {

    @Bean
    public PlatformSmsPolicy platformSmsPolicy(
            @Value("${rumi.platform-sms.preview-ttl:PT10M}") Duration previewTtl,
            @Value("${rumi.platform-sms.max-per-send:200}") int maxPerSend,
            @Value("${rumi.platform-sms.max-per-hour:300}") int maxPerHour,
            @Value("${rumi.platform-sms.price-usd:0.05}") BigDecimal priceUsd) {
        return new PlatformSmsPolicy(previewTtl, maxPerSend, maxPerHour, priceUsd);
    }
}
