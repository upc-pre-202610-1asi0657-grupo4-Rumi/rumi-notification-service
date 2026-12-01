package com.rumi.notification.infrastructure.persistence;

import com.rumi.notification.domain.model.PlatformSmsCampaign;
import com.rumi.notification.domain.model.PlatformSmsTemplate;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One row of platform_sms_campaigns (T10e): a preview and, once confirmed, its send. No phone.
 */
@Entity
@Table(name = "platform_sms_campaigns")
public class PlatformSmsCampaignJpaEntity {

    @Id
    @Column(name = "id")
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "template", nullable = false, length = 30)
    private PlatformSmsTemplate template;

    @Column(name = "text", nullable = false, length = 160)
    private String text;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "preview_recipients", nullable = false)
    private int previewRecipients;

    @Column(name = "estimated_cost_usd", nullable = false, precision = 10, scale = 2)
    private BigDecimal estimatedCostUsd;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private PlatformSmsCampaign.Status status;

    @Column(name = "reason", length = 500)
    private String reason;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "sent_recipients", nullable = false)
    private int sentRecipients;

    protected PlatformSmsCampaignJpaEntity() {
    }

    PlatformSmsCampaignJpaEntity(PlatformSmsCampaign campaign) {
        this.id = campaign.getId();
        this.template = campaign.getTemplate();
        this.text = campaign.getText();
        this.createdBy = campaign.getCreatedBy();
        this.createdAt = campaign.getCreatedAt();
        this.expiresAt = campaign.getExpiresAt();
        this.previewRecipients = campaign.getPreviewRecipients();
        this.estimatedCostUsd = campaign.getEstimatedCostUsd();
        this.status = campaign.getStatus();
        this.reason = campaign.getReason();
        this.sentAt = campaign.getSentAt();
        this.sentRecipients = campaign.getSentRecipients();
    }

    PlatformSmsCampaign toDomain() {
        return new PlatformSmsCampaign(id, template, text, createdBy, createdAt, expiresAt, previewRecipients,
                estimatedCostUsd, status, reason, sentAt, sentRecipients);
    }
}
