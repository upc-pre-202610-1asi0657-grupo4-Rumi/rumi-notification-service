package com.rumi.notification.infrastructure.web;

import com.rumi.notification.application.PlatformSmsPreview;
import com.rumi.notification.application.PlatformSmsRateLimitException;
import com.rumi.notification.application.PlatformSmsReceipt;
import com.rumi.notification.application.PlatformSmsService;
import com.rumi.notification.domain.model.PlatformSmsStateException;
import com.rumi.notification.domain.model.PlatformSmsTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PlatformSmsController.class)
class PlatformSmsControllerTest {

    private static final UUID ADMIN = UUID.fromString("a1a1a1a1-0000-4000-8000-000000000001");
    private static final UUID PREVIEW = UUID.fromString("2c4e6a8b-1d3f-4b5c-9e7a-0f2d4b6c8e1a");
    private static final String REASON = "Simulacro nacional del 5 de diciembre";
    private static final String BASE = "/api/v1/platform/communications/sms";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PlatformSmsService platformSms;

    private static MockHttpServletRequestBuilder as(String role, MockHttpServletRequestBuilder request) {
        return request.header("X-User-Id", ADMIN.toString()).header("X-Role", role)
                .contentType(MediaType.APPLICATION_JSON);
    }

    @Test
    void anAdminPreviewsADrill() throws Exception {
        when(platformSms.preview(ADMIN, PlatformSmsTemplate.DRILL_SCHEDULED,
                Map.of("scheduledAt", "2026-12-05T10:00:00-05:00")))
                .thenReturn(new PlatformSmsPreview(PREVIEW, "Rumi: simulacro", 15, 37, new BigDecimal("1.85"),
                        Instant.parse("2026-11-30T15:10:00Z")));

        mockMvc.perform(as("PLATFORM_ADMIN", post(BASE + "/preview"))
                        .content("{\"template\":\"DRILL_SCHEDULED\",\"params\":{\"scheduledAt\":"
                                + "\"2026-12-05T10:00:00-05:00\"}}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.previewId").value(PREVIEW.toString()))
                .andExpect(jsonPath("$.text").value("Rumi: simulacro"))
                .andExpect(jsonPath("$.length").value(15))
                .andExpect(jsonPath("$.recipients").value(37))
                .andExpect(jsonPath("$.estimatedCostUsd").value(1.85))
                .andExpect(jsonPath("$.expiresAt").value("2026-11-30T15:10:00Z"));
    }

    @Test
    void anAdminConfirmsTheSend() throws Exception {
        when(platformSms.send(ADMIN, PREVIEW, REASON, true)).thenReturn(new PlatformSmsReceipt(PREVIEW, 37));

        mockMvc.perform(as("PLATFORM_ADMIN", post(BASE))
                        .content("{\"previewId\":\"" + PREVIEW + "\",\"reason\":\"" + REASON + "\",\"confirm\":true}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.campaignId").value(PREVIEW.toString()))
                .andExpect(jsonPath("$.recipients").value(37));
        verify(platformSms).send(eq(ADMIN), eq(PREVIEW), eq(REASON), eq(true));
    }

    @Test
    void supportAndBuildingRolesAreForbiddenAndNoIdentityIsUnauthorized() throws Exception {
        String body = "{\"template\":\"CHANNEL_TEST\"}";
        mockMvc.perform(as("PLATFORM_SUPPORT", post(BASE + "/preview")).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Only an Admin Rumi sends platform SMS"));
        mockMvc.perform(as("ADMINISTRATOR", post(BASE + "/preview")).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(BASE + "/preview").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(platformSms);
    }

    @Test
    void anUnknownTemplateOrAnIncompleteSendIsABadRequest() throws Exception {
        mockMvc.perform(as("PLATFORM_ADMIN", post(BASE + "/preview")).content("{\"template\":\"FREE_TEXT\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(as("PLATFORM_ADMIN", post(BASE)).content("{\"previewId\":\"" + PREVIEW + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.reason").exists())
                .andExpect(jsonPath("$.errors.confirm").exists());
        verifyNoInteractions(platformSms);
    }

    @Test
    void anExpiredPreviewIsAConflictAndTheHourlyCapIsTooManyRequests() throws Exception {
        String body = "{\"previewId\":\"" + PREVIEW + "\",\"reason\":\"" + REASON + "\",\"confirm\":true}";
        when(platformSms.send(any(), any(), anyString(), anyBoolean()))
                .thenThrow(new PlatformSmsStateException("The preview " + PREVIEW + " expired; ask for a new one"))
                .thenThrow(new PlatformSmsRateLimitException("cap"));

        mockMvc.perform(as("PLATFORM_ADMIN", post(BASE)).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("The preview " + PREVIEW + " expired; ask for a new one"));
        mockMvc.perform(as("PLATFORM_ADMIN", post(BASE)).content(body))
                .andExpect(status().isTooManyRequests());
    }
}
