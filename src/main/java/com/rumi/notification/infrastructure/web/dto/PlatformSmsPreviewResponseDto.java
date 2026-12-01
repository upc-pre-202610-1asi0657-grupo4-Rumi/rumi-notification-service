package com.rumi.notification.infrastructure.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Schema(name = "PlatformSmsPreviewResponse", description = "What the SMS would say, to how many and at what cost")
public record PlatformSmsPreviewResponseDto(
        @Schema(description = "Id to confirm the send with", example = "2c4e6a8b-1d3f-4b5c-9e7a-0f2d4b6c8e1a")
        UUID previewId,
        @Schema(description = "Canonical text written by the service (one GSM-7 segment, no accents)")
        String text,
        @Schema(description = "Characters of the text (at most 160)", example = "121")
        int length,
        @Schema(description = "Members with an alert phone and consent today", example = "37")
        int recipients,
        @Schema(description = "Estimated cost in USD", example = "1.85")
        BigDecimal estimatedCostUsd,
        @Schema(description = "Until when the preview can be confirmed", example = "2026-11-30T15:10:00Z")
        Instant expiresAt
) {
}
