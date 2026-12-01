package com.rumi.notification.infrastructure.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

@Schema(name = "PlatformSmsSendRequest", description = "Confirmation of a previewed platform SMS")
public record PlatformSmsSendRequestDto(
        @Schema(description = "Id of the preview", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        UUID previewId,
        @Schema(description = "Why it is sent (10 to 500 characters); it goes to the audit log",
                example = "Simulacro nacional del 5 de diciembre", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        @Size(max = 500)
        String reason,
        @Schema(description = "Must be true", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull
        Boolean confirm
) {
}
