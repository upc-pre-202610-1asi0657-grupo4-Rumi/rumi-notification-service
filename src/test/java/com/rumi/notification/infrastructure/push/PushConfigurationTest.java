package com.rumi.notification.infrastructure.push;

import com.rumi.notification.domain.service.PushGatewayClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Which PushGatewayClient the service starts with, and when it refuses to start. The service account files are
 * generated here with a throwaway key: no real credentials are involved.
 */
class PushConfigurationTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
            .withUserConfiguration(PushConfiguration.class);

    @TempDir
    Path directory;

    @Test
    void theFakeIsTheDefault() {
        context.run(started -> assertThat(started.getBean(PushGatewayClient.class))
                .isInstanceOf(FakePushGatewayClient.class));
    }

    @Test
    void anEmptyProviderAsDockerComposeSetsItWithoutCredentialsIsTheFake() {
        context.withPropertyValues("rumi.push.provider=")
                .run(started -> assertThat(started.getBean(PushGatewayClient.class))
                        .isInstanceOf(FakePushGatewayClient.class));
    }

    @Test
    void fcmStartsWithAServiceAccountAndAProject() throws Exception {
        Path file = serviceAccount();

        context.withPropertyValues("rumi.push.provider=fcm", "rumi.push.fcm.project-id=rumi-test",
                        "rumi.push.fcm.credentials-path=" + file)
                .run(started -> assertThat(started.getBean(PushGatewayClient.class))
                        .isInstanceOf(FcmPushGatewayClient.class));
    }

    @Test
    void fcmDoesNotStartWithoutTheFile() {
        Path missing = directory.resolve("missing.json");

        assertStartupFails(missing.toString(), "Firebase credentials file " + missing
                + " does not exist or cannot be read by the service");
    }

    @Test
    void fcmDoesNotStartWithAnEmptyFile() throws Exception {
        Path empty = Files.createFile(directory.resolve("empty.json"));

        assertStartupFails(empty.toString(), "Firebase credentials file " + empty + " is empty");
    }

    @Test
    void fcmDoesNotStartWithAFileThatIsNotAServiceAccountAndNeverShowsItsContent() throws Exception {
        Path invalid = Files.writeString(directory.resolve("invalid.json"),
                "{\"type\":\"authorized_user\",\"refresh_token\":\"do-not-print-me-123\"", StandardCharsets.UTF_8);

        context.withPropertyValues("rumi.push.provider=fcm", "rumi.push.fcm.project-id=rumi-test",
                        "rumi.push.fcm.credentials-path=" + invalid)
                .run(started -> assertThat(started).getFailure()
                        .rootCause()
                        .hasMessage("Firebase credentials file " + invalid + " is not a valid service account file")
                        .hasMessageNotContaining("do-not-print-me"));
    }

    @Test
    void fcmDoesNotStartWithoutThePath() {
        context.withPropertyValues("rumi.push.provider=fcm", "rumi.push.fcm.project-id=rumi-test")
                .run(started -> assertThat(started).getFailure().rootCause()
                        .hasMessage("rumi.push.provider=fcm needs FIREBASE_CREDENTIALS_PATH (the service account file)"));
    }

    @Test
    void fcmDoesNotStartWithoutTheProject() throws Exception {
        Path file = serviceAccount();

        context.withPropertyValues("rumi.push.provider=fcm", "rumi.push.fcm.credentials-path=" + file)
                .run(started -> assertThat(started).getFailure().rootCause()
                        .hasMessage("rumi.push.provider=fcm needs FIREBASE_PROJECT_ID"));
    }

    @Test
    void anUnknownProviderDoesNotStart() {
        context.withPropertyValues("rumi.push.provider=legacy")
                .run(started -> assertThat(started).getFailure().rootCause()
                        .hasMessage("Unknown rumi.push.provider 'legacy'; expected fake or fcm"));
    }

    private void assertStartupFails(String path, String message) {
        context.withPropertyValues("rumi.push.provider=fcm", "rumi.push.fcm.project-id=rumi-test",
                        "rumi.push.fcm.credentials-path=" + path)
                .run(started -> assertThat(started).getFailure().rootCause().hasMessage(message));
    }

    /** A service account file with a key generated for this test only. */
    private Path serviceAccount() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        String pem = "-----BEGIN PRIVATE KEY-----\\n"
                + Base64.getEncoder().encodeToString(generator.generateKeyPair().getPrivate().getEncoded())
                + "\\n-----END PRIVATE KEY-----\\n";
        String json = "{\"type\":\"service_account\",\"project_id\":\"rumi-test\",\"private_key_id\":\"test-key\","
                + "\"private_key\":\"" + pem + "\",\"client_email\":\"push@rumi-test.iam.gserviceaccount.com\","
                + "\"client_id\":\"123\",\"token_uri\":\"https://oauth2.googleapis.com/token\"}";
        return Files.writeString(directory.resolve("service-account.json"), json, StandardCharsets.UTF_8);
    }
}
