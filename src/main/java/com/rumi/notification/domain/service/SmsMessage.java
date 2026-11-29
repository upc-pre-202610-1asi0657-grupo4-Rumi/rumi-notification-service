package com.rumi.notification.domain.service;

import java.time.Duration;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One SMS of an alert: a Peruvian mobile number in E.164, a text of one GSM-7 segment (see {@link #isOneGsmSegment}),
 * how long the provider may keep trying ({@code timeToLive}) and the idempotency key of the dispatch.
 * {@link #toString()} masks the number and leaves out the text.
 */
public record SmsMessage(String to, String text, Duration timeToLive, String idempotencyKey) {

    /** One SMS segment in GSM-7 holds 160 characters; a single character outside GSM-7 turns it into UCS-2 (70). */
    public static final int MAX_LENGTH = 160;

    private static final Pattern PERU_MOBILE = Pattern.compile("\\+519[0-9]{8}");
    /**
     * Characters an alert SMS may use: plain ASCII letters, digits and a few signs, all in the basic GSM-7 table and
     * none in its extension table (which counts double). No accents and no ñ, so no aggregator turns it into UCS-2.
     */
    private static final Pattern SAFE_GSM = Pattern.compile("[A-Za-z0-9 .,:()/+-]*");

    public SmsMessage {
        if (!isPeruvianMobile(to)) {
            throw new IllegalArgumentException("The SMS recipient must be a Peruvian mobile number in E.164");
        }
        if (text == null || text.isBlank() || !isOneGsmSegment(text)) {
            throw new IllegalArgumentException("The SMS text must fit one GSM-7 segment of " + MAX_LENGTH
                    + " characters without accents");
        }
        Objects.requireNonNull(timeToLive, "Time to live is required");
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("Idempotency key is required");
        }
    }

    public static boolean isPeruvianMobile(String phone) {
        return phone != null && PERU_MOBILE.matcher(phone).matches();
    }

    public static boolean isOneGsmSegment(String text) {
        return text.length() <= MAX_LENGTH && SAFE_GSM.matcher(text).matches();
    }

    /** {@code +51******321}: only the country code and the last three digits. */
    public static String mask(String phone) {
        if (phone == null || phone.length() < 6) {
            return "***";
        }
        return phone.substring(0, 3) + "*".repeat(phone.length() - 6) + phone.substring(phone.length() - 3);
    }

    public String maskedRecipient() {
        return mask(to);
    }

    @Override
    public String toString() {
        return "SmsMessage[to=" + maskedRecipient() + ", idempotencyKey=" + idempotencyKey + "]";
    }
}
