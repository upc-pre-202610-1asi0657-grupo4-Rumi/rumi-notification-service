package com.rumi.notification.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * What a confirmed send would do: the canonical text, its length, the recipients today and the estimated cost.
 */
public record PlatformSmsPreview(UUID previewId, String text, int length, int recipients, BigDecimal estimatedCostUsd,
                                 Instant expiresAt) {
}
