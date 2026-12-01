package com.rumi.notification.infrastructure.web.dto;

import com.rumi.notification.domain.model.PlatformSmsTemplate;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.Map;

@Schema(name = "PlatformSmsPreviewRequest", description = "Template of the platform SMS and its parameters")
public record PlatformSmsPreviewRequestDto(
        @Schema(description = "LATEST_EARTHQUAKE, DRILL_SCHEDULED or CHANNEL_TEST", example = "DRILL_SCHEDULED",
                requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        PlatformSmsTemplate template,
        @Schema(description = "DRILL_SCHEDULED needs scheduledAt (ISO 8601 with offset, in the next 90 days); the other "
                + "templates take none", example = "{\"scheduledAt\": \"2026-12-05T10:00:00-05:00\"}",
                nullable = true)
        Map<String, String> params
) {
}
