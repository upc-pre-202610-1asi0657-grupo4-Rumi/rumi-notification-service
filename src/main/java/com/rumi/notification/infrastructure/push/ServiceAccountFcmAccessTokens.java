package com.rumi.notification.infrastructure.push;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.ServiceAccountCredentials;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Access tokens from the Firebase service account file. The file is read once, when the service starts, and only
 * here; nothing of it is logged. google-auth-library caches the token and refreshes it before it expires.
 */
public class ServiceAccountFcmAccessTokens implements FcmAccessTokens {

    static final String SCOPE = "https://www.googleapis.com/auth/firebase.messaging";

    private final GoogleCredentials credentials;

    private ServiceAccountFcmAccessTokens(GoogleCredentials credentials) {
        this.credentials = credentials;
    }

    /**
     * Loads the service account. Fails with a message that names the path and the problem, never the content: a
     * missing, empty or unreadable file, or one that is not a service account.
     */
    public static ServiceAccountFcmAccessTokens load(String credentialsPath) {
        if (credentialsPath == null || credentialsPath.isBlank()) {
            throw new IllegalStateException(
                    "rumi.push.provider=fcm needs FIREBASE_CREDENTIALS_PATH (the service account file)");
        }
        Path file = Path.of(credentialsPath);
        if (!Files.isRegularFile(file) || !Files.isReadable(file)) {
            throw new IllegalStateException("Firebase credentials file " + credentialsPath
                    + " does not exist or cannot be read by the service");
        }
        try {
            if (Files.size(file) == 0) {
                throw new IllegalStateException("Firebase credentials file " + credentialsPath + " is empty");
            }
        } catch (IOException unreadable) {
            throw new IllegalStateException("Firebase credentials file " + credentialsPath + " cannot be read");
        }
        try (InputStream content = Files.newInputStream(file)) {
            return new ServiceAccountFcmAccessTokens(
                    ServiceAccountCredentials.fromStream(content).createScoped(List.of(SCOPE)));
        } catch (IOException | RuntimeException invalid) {
            // The cause is left out on purpose: a parser message could quote part of the file.
            throw new IllegalStateException("Firebase credentials file " + credentialsPath
                    + " is not a valid service account file");
        }
    }

    @Override
    public String accessToken() throws IOException {
        credentials.refreshIfExpired();
        return credentials.getAccessToken().getTokenValue();
    }
}
