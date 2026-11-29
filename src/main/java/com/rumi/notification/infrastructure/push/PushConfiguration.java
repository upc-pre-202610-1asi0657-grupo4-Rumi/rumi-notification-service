package com.rumi.notification.infrastructure.push;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rumi.notification.domain.service.PushGatewayClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the PushGatewayClient chosen by rumi.push.provider: fake by default, also when PUSH_PROVIDER is empty (Docker
 * Compose without FIREBASE_CREDENTIALS_PATH), or fcm. With fcm the service does not start unless the project id is
 * set and the credentials file exists, can be read and is a service account: a misconfigured demo fails at once
 * instead of silently not pushing.
 */
@Configuration
@EnableConfigurationProperties(PushProperties.class)
public class PushConfiguration {

    @Bean
    public PushGatewayClient pushGatewayClient(PushProperties properties, ObjectMapper objectMapper) {
        return switch (properties.provider()) {
            case "fake" -> new FakePushGatewayClient();
            case "fcm" -> new FcmPushGatewayClient(
                    ServiceAccountFcmAccessTokens.load(properties.fcm().credentialsPath()), objectMapper,
                    properties.fcm());
            default -> throw new IllegalStateException(
                    "Unknown rumi.push.provider '" + properties.provider() + "'; expected fake or fcm");
        };
    }
}
