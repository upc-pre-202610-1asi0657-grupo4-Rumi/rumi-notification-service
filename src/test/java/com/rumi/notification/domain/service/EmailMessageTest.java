package com.rumi.notification.domain.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmailMessageTest {

    @Test
    void toStringMasksTheRecipientAndLeavesOutTheBodies() {
        EmailMessage message = new EmailMessage("ana.torres@rumi.pe", "Asunto", "<a href=\"x#token=secreto\">",
                "x#token=secreto", "alert:1");

        assertThat(message.toString())
                .isEqualTo("EmailMessage[to=a***@rumi.pe, idempotencyKey=alert:1]")
                .doesNotContain("secreto");
    }

    @Test
    void masksOddAddresses() {
        assertThat(EmailMessage.mask("@rumi.pe")).isEqualTo("***");
        assertThat(EmailMessage.mask("sin-arroba")).isEqualTo("***");
        assertThat(EmailMessage.mask(null)).isEqualTo("***");
    }

    @Test
    void requiresEveryPart() {
        assertThatThrownBy(() -> new EmailMessage("a@rumi.pe", "Asunto", "<p>x</p>", "x", " "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
