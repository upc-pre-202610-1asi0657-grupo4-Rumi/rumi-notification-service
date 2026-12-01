package com.rumi.notification.infrastructure.push;

import java.io.IOException;

/**
 * Gives the OAuth 2.0 access token that FCM HTTP v1 expects (scope firebase.messaging), refreshing it when it is
 * about to expire. Production uses the service account file; tests use a fixed value.
 */
@FunctionalInterface
public interface FcmAccessTokens {

    String accessToken() throws IOException;
}
