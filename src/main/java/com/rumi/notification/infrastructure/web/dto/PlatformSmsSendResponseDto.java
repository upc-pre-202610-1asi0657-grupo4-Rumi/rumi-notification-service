package com.rumi.notification.infrastructure.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

@Schema(name = "PlatformSmsSendResponse", description = "The platform SMS was accepted and audited")
public record PlatformSmsSendResponseDto(
        @Schema(description = "Id of the send (the id of the preview)") UUID campaignId,
        @Schema(description = "Members that get the SMS", example = "37") int recipients
) {
}
