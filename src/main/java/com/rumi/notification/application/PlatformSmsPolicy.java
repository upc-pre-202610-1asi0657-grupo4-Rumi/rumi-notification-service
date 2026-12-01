package com.rumi.notification.application;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Objects;

/**
 * Limits of the platform SMS (T10e), so a mistake of the staff cannot empty the balance of the provider.
 *
 * @param previewTtl  how long a preview can be confirmed
 * @param maxPerSend  most recipients of one send
 * @param maxPerHour  most platform SMS sent in the last hour, across sends
 * @param priceUsd    estimated price of one SMS, for the cost shown in the preview
 */
public record PlatformSmsPolicy(Duration previewTtl, int maxPerSend, int maxPerHour, BigDecimal priceUsd) {

    public PlatformSmsPolicy {
        Objects.requireNonNull(previewTtl, "Preview time to live is required");
        Objects.requireNonNull(priceUsd, "Price is required");
        if (previewTtl.isNegative() || previewTtl.isZero() || maxPerSend <= 0 || maxPerHour <= 0
                || priceUsd.signum() < 0) {
            throw new IllegalArgumentException("Invalid limits of the platform SMS");
        }
    }
}
