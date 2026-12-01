package com.rumi.notification.infrastructure.push;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rumi.notification.domain.service.PushMessage;
import com.rumi.notification.domain.service.PushSendException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * Manual check of the real FCM project, skipped unless FCM_CHECK_CREDENTIALS_PATH is set. It sends one message with
 * {@code validate_only: true} (FCM checks it and delivers nothing) to a made-up token: the credentials and the
 * project work when FCM answers about the token (400 INVALID_ARGUMENT or 404 UNREGISTERED) instead of about the
 * caller (401, 403). Only the HTTP status and the error code are printed, never the file nor the token.
 *
 * <pre>
 * FCM_CHECK_CREDENTIALS_PATH=/path/outside/the/repo/service-account.json FCM_CHECK_PROJECT_ID=rumi-90e72 \
 *   ./mvnw -q test -Dtest=FcmValidateOnlyCheck -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 */
@EnabledIfEnvironmentVariable(named = "FCM_CHECK_CREDENTIALS_PATH", matches = ".+")
class FcmValidateOnlyCheck {

    @Test
    void fcmAcceptsTheCredentialsAndRejectsOnlyTheMadeUpToken() {
        PushProperties.Fcm settings = new PushProperties.Fcm(System.getenv("FCM_CHECK_PROJECT_ID"),
                System.getenv("FCM_CHECK_CREDENTIALS_PATH"), null, null, null, true);
        FcmPushGatewayClient client = new FcmPushGatewayClient(
                ServiceAccountFcmAccessTokens.load(settings.credentialsPath()), new ObjectMapper(), settings);
        PushMessage message = new PushMessage("rumi-made-up-token-" + UUID.randomUUID(), "Rumi · validate only",
                "This message is only validated by FCM, never delivered.", Map.of(), null, Duration.ofMinutes(1),
                "fcm-validate-only-check");

        PushSendException failure = catchThrowableOfType(PushSendException.class, () -> client.send(message));

        System.out.println("FCM validate_only result: " + (failure == null ? "200 (accepted)"
                : failure.getMessage() + ", outcome " + failure.outcome() + ", token rejected "
                + failure.tokenRejected()));
        assertThat(failure).as("FCM never accepts a made-up token").isNotNull();
        assertThat(failure.tokenRejected()).as("FCM answered about the token, so the caller was accepted").isTrue();
    }
}
