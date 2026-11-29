package com.rumi.notification.infrastructure.sms;

import com.rumi.notification.domain.service.SmsSender;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class SmsConfigurationTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(SmsConfiguration.class);

    @Test
    void theFakeIsTheDefaultAlsoWhenTheProviderIsEmpty() {
        context.run(started -> assertThat(started.getBean(SmsSender.class)).isInstanceOf(FakeSmsSender.class));
        context.withPropertyValues("rumi.sms.provider=")
                .run(started -> assertThat(started.getBean(SmsSender.class)).isInstanceOf(FakeSmsSender.class));
    }

    @Test
    void anUnknownProviderDoesNotStart() {
        context.withPropertyValues("rumi.sms.provider=fortuna")
                .run(started -> assertThat(started).getFailure().rootCause()
                        .hasMessageStartingWith("Unknown rumi.sms.provider 'fortuna'"));
    }
}
