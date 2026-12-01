package com.rumi.notification.infrastructure.sms;

import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.service.SmsMessage;
import com.rumi.notification.domain.service.SmsSendException;
import com.rumi.notification.domain.service.SmsSender;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class AsyncPlatformSmsDispatcherTest {

    private static final UUID CAMPAIGN = UUID.fromString("2c4e6a8b-1d3f-4b5c-9e7a-0f2d4b6c8e1a");
    private static final UUID ANA = UUID.fromString("d4e5f6a7-b8c9-4d0e-9f1a-2b3c4d5e6f70");
    private static final AlertRecipient RECIPIENT = new AlertRecipient(ANA, UUID.randomUUID(), "ana@rumi.pe",
            "+51987654321");

    @Test
    void sendsTheCanonicalTextWithAKeyPerCampaignAndUser() {
        FakeSmsSender sender = new FakeSmsSender();

        new AsyncPlatformSmsDispatcher(sender).send(CAMPAIGN, "Rumi: mensaje de prueba.", RECIPIENT);

        assertThat(sender.sent()).singleElement().satisfies(message -> {
            assertThat(message.to()).isEqualTo("+51987654321");
            assertThat(message.text()).isEqualTo("Rumi: mensaje de prueba.");
            assertThat(message.idempotencyKey()).isEqualTo("platform-sms:" + CAMPAIGN + ":" + ANA);
            assertThat(message.timeToLive()).isEqualTo(Duration.ofHours(1));
        });
    }

    @Test
    void aFailureOfTheProviderIsLoggedAndNeverRetried() {
        int[] attempts = {0};
        SmsSender failing = message -> {
            attempts[0]++;
            throw new SmsSendException(SmsSendException.Outcome.TRANSIENT, "throttled", null);
        };

        assertThatCode(() -> new AsyncPlatformSmsDispatcher(failing).send(CAMPAIGN, "Rumi: prueba.", RECIPIENT))
                .doesNotThrowAnyException();
        assertThat(attempts[0]).isEqualTo(1);
    }

    @Test
    void withoutATransactionItSendsRightAway() throws InterruptedException {
        FakeSmsSender sender = new FakeSmsSender();
        AsyncPlatformSmsDispatcher dispatcher = new AsyncPlatformSmsDispatcher(sender);

        dispatcher.dispatch(CAMPAIGN, "Rumi: prueba.", java.util.List.of(RECIPIENT));
        dispatcher.shutdown();

        assertThat(sender.sent()).extracting(SmsMessage::idempotencyKey)
                .containsExactly("platform-sms:" + CAMPAIGN + ":" + ANA);
    }
}
