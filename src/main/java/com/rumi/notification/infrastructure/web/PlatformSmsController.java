package com.rumi.notification.infrastructure.web;

import com.rumi.notification.application.PlatformSmsPreview;
import com.rumi.notification.application.PlatformSmsReceipt;
import com.rumi.notification.application.PlatformSmsService;
import com.rumi.notification.infrastructure.web.dto.PlatformSmsPreviewRequestDto;
import com.rumi.notification.infrastructure.web.dto.PlatformSmsPreviewResponseDto;
import com.rumi.notification.infrastructure.web.dto.PlatformSmsSendRequestDto;
import com.rumi.notification.infrastructure.web.dto.PlatformSmsSendResponseDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Platform SMS with closed templates (T10e-b), for a PLATFORM_ADMIN: first a preview, then the confirmed send.
 */
@RestController
@RequestMapping("/api/v1/platform/communications/sms")
@Tag(name = "Platform: SMS", description = "SMS of the staff of Rumi to the members of the buildings (T10e)")
@ApiResponse(responseCode = "401", description = "No identity from the gateway",
        content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "403", description = "Not a PLATFORM_ADMIN",
        content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                schema = @Schema(implementation = ProblemDetail.class)))
public class PlatformSmsController {

    private final PlatformSmsService platformSms;

    public PlatformSmsController(PlatformSmsService platformSms) {
        this.platformSms = platformSms;
    }

    @Operation(summary = "Preview a platform SMS",
            description = "Writes the canonical text of the template (one GSM-7 segment, no free text) and counts the "
                    + "members who gave an alert phone with consent. LATEST_EARTHQUAKE uses the latest earthquake "
                    + "reported by the IGP and says it is not an official alert; DRILL_SCHEDULED needs "
                    + "params.scheduledAt; CHANNEL_TEST takes nothing. The preview expires in 10 minutes.")
    @ApiResponse(responseCode = "201", description = "Preview created")
    @ApiResponse(responseCode = "400", description = "Unknown template, or a missing or invalid scheduledAt",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "LATEST_EARTHQUAKE without an earthquake reported by the IGP",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @PostMapping("/preview")
    @ResponseStatus(HttpStatus.CREATED)
    public PlatformSmsPreviewResponseDto preview(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Id", required = false) String userId,
            @Parameter(hidden = true) @RequestHeader(value = "X-Role", required = false) String role,
            @Valid @RequestBody PlatformSmsPreviewRequestDto request
    ) {
        PlatformAdmin admin = PlatformAdmin.from(userId, role);
        PlatformSmsPreview preview = platformSms.preview(admin.userId(), request.template(), request.params());
        return new PlatformSmsPreviewResponseDto(preview.previewId(), preview.text(), preview.length(),
                preview.recipients(), preview.estimatedCostUsd(), preview.expiresAt());
    }

    @Operation(summary = "Send a previewed platform SMS",
            description = "Sends the text of the preview to the members with an alert phone and consent, read again "
                    + "now. Needs confirm=true and a reason; only the admin who asked for the preview can send it, "
                    + "once, before it expires. At most 200 recipients per send and 300 platform SMS per hour. The "
                    + "send is announced to IAM for the audit log (PLATFORM_SMS_SENT), without phones or text.")
    @ApiResponse(responseCode = "202", description = "Accepted and audited; the SMS are on their way")
    @ApiResponse(responseCode = "400", description = "No previewId or reason, a reason too short, or confirm not true",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "Unknown, expired or already sent preview, a preview of another "
            + "admin, nobody to send to, or more recipients than a send allows",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "429", description = "The cap of platform SMS per hour would be exceeded",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public PlatformSmsSendResponseDto send(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Id", required = false) String userId,
            @Parameter(hidden = true) @RequestHeader(value = "X-Role", required = false) String role,
            @Valid @RequestBody PlatformSmsSendRequestDto request
    ) {
        PlatformAdmin admin = PlatformAdmin.from(userId, role);
        PlatformSmsReceipt receipt = platformSms.send(admin.userId(), request.previewId(), request.reason(),
                Boolean.TRUE.equals(request.confirm()));
        return new PlatformSmsSendResponseDto(receipt.campaignId(), receipt.recipients());
    }
}
