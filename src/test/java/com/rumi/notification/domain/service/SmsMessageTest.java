package com.rumi.notification.domain.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SmsMessageTest {

    private static final String MOBILE = "+51987654321";
    private static final Duration TTL = Duration.ofMinutes(30);

    @Test
    void anSmsOfOneGsmSegmentToAPeruvianMobile() {
        SmsMessage message = new SmsMessage(MOBILE, "x".repeat(160), TTL, "alert:a:u:sms");

        assertThat(message.maskedRecipient()).isEqualTo("+51******321");
        assertThat(message.toString()).contains("+51******321").doesNotContain(MOBILE).doesNotContain("xxx");
    }

    @ParameterizedTest
    @ValueSource(strings = {"987654321", "+51187654321", "+5198765432", "+52987654321"})
    void onlyPeruvianMobilesInE164(String phone) {
        assertThatThrownBy(() -> new SmsMessage(phone, "Hola", TTL, "key"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"anomalía", "señal", "Atención", "llave [x]", "precio 10€", "a~b", "a\nb"})
    void aCharacterThatIsNotPlainGsm7IsRejectedBecauseItWouldDoubleTheCost(String text) {
        assertThat(SmsMessage.isOneGsmSegment(text)).isFalse();
        assertThatThrownBy(() -> new SmsMessage(MOBILE, text, TTL, "key"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void moreThan160CharactersIsTwoSegmentsAndIsRejected() {
        assertThatThrownBy(() -> new SmsMessage(MOBILE, "x".repeat(161), TTL, "key"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("160");
    }
}
