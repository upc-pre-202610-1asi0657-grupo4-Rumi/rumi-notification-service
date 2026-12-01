package com.rumi.notification.application;

import com.rumi.notification.domain.event.NotificationEventOutbox;
import com.rumi.notification.domain.event.PlatformSmsSent;
import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.model.PlatformSmsCampaign;
import com.rumi.notification.domain.model.PlatformSmsStateException;
import com.rumi.notification.domain.model.PlatformSmsTemplate;
import com.rumi.notification.domain.repository.AlertRecipientRepository;
import com.rumi.notification.domain.repository.LatestReportedEarthquakeRepository;
import com.rumi.notification.domain.repository.PlatformSmsCampaignRepository;
import com.rumi.notification.domain.service.PlatformSmsDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Platform SMS with closed templates (T10e-b). A PLATFORM_ADMIN asks for a preview (the canonical text written by the
 * service, the recipients and the estimated cost) and then confirms it with a reason. Only the members of the buildings
 * who gave an alert phone with consent (alert_recipients) get it, each once, read again when sending.
 * <ul>
 *   <li>Caps: at most {@link PlatformSmsPolicy#maxPerSend()} recipients per send (409) and
 *       {@link PlatformSmsPolicy#maxPerHour()} platform SMS per hour (429).</li>
 *   <li>The send is announced to IAM by the outbox (PlatformSmsSent) in the same transaction, so the audit log of the
 *       platform keeps who sent what, to how many and why.</li>
 *   <li>No phone and no text reach the logs or the event.</li>
 * </ul>
 */
@Service
public class PlatformSmsService {

    private static final Logger LOGGER = LoggerFactory.getLogger(PlatformSmsService.class);
    private static final Duration HOUR = Duration.ofHours(1);
    static final int MIN_REASON_LENGTH = 10;
    static final int MAX_REASON_LENGTH = 500;

    private final PlatformSmsCampaignRepository campaigns;
    private final AlertRecipientRepository recipients;
    private final LatestReportedEarthquakeRepository earthquakes;
    private final PlatformSmsDispatcher dispatcher;
    private final NotificationEventOutbox outbox;
    private final PlatformSmsPolicy policy;
    private final Clock clock;

    @SuppressWarnings("java:S107")
    public PlatformSmsService(PlatformSmsCampaignRepository campaigns, AlertRecipientRepository recipients,
                              LatestReportedEarthquakeRepository earthquakes, PlatformSmsDispatcher dispatcher,
                              NotificationEventOutbox outbox, PlatformSmsPolicy policy, Clock clock) {
        this.campaigns = campaigns;
        this.recipients = recipients;
        this.earthquakes = earthquakes;
        this.dispatcher = dispatcher;
        this.outbox = outbox;
        this.policy = policy;
        this.clock = clock;
    }

    @Transactional
    public PlatformSmsPreview preview(UUID actorId, PlatformSmsTemplate template, Map<String, String> params) {
        if (template == null) {
            throw new IllegalArgumentException("template is required");
        }
        Instant now = now();
        String text = PlatformSmsTexts.compose(template, params,
                template == PlatformSmsTemplate.LATEST_EARTHQUAKE ? earthquakes.findForUpdate().orElse(null) : null,
                now);
        int count = members().size();
        BigDecimal cost = policy.priceUsd().multiply(BigDecimal.valueOf(count)).setScale(2, RoundingMode.HALF_UP);
        PlatformSmsCampaign campaign = PlatformSmsCampaign.preview(UUID.randomUUID(), template, text, actorId, now,
                now.plus(policy.previewTtl()), count, cost);
        campaigns.save(campaign);
        return new PlatformSmsPreview(campaign.getId(), text, text.length(), count, cost, campaign.getExpiresAt());
    }

    @Transactional
    public PlatformSmsReceipt send(UUID actorId, UUID previewId, String reason, boolean confirm) {
        if (previewId == null) {
            throw new IllegalArgumentException("previewId is required");
        }
        if (!confirm) {
            throw new IllegalArgumentException("Sending an SMS to the members needs confirm=true");
        }
        String checkedReason = requireReason(reason);
        PlatformSmsCampaign campaign = campaigns.findForUpdate(previewId)
                .orElseThrow(() -> new PlatformSmsStateException("No preview has the id " + previewId));
        Instant now = now();
        campaign.requireSendableBy(actorId, now);
        List<AlertRecipient> members = members();
        if (members.isEmpty()) {
            throw new PlatformSmsStateException("No member of a building has an alert phone with consent");
        }
        if (members.size() > policy.maxPerSend()) {
            throw new PlatformSmsStateException("The SMS would reach " + members.size() + " members; a send reaches "
                    + "at most " + policy.maxPerSend());
        }
        int sentLastHour = campaigns.countSentSince(now.minus(HOUR));
        if (sentLastHour + members.size() > policy.maxPerHour()) {
            throw new PlatformSmsRateLimitException(sentLastHour + " platform SMS were sent in the last hour; "
                    + members.size() + " more would exceed the cap of " + policy.maxPerHour());
        }
        campaign.send(actorId, checkedReason, members.size(), now);
        campaigns.save(campaign);
        outbox.add(PlatformSmsSent.of(campaign));
        dispatcher.dispatch(campaign.getId(), campaign.getText(), members);
        LOGGER.info("Platform SMS {} ({}) sent to {} member(s) by PLATFORM_ADMIN {}", campaign.getId(),
                campaign.getTemplate(), members.size(), actorId);
        return new PlatformSmsReceipt(campaign.getId(), members.size());
    }

    /** One entry per user with consent, whatever the number of its buildings. */
    private List<AlertRecipient> members() {
        Map<UUID, AlertRecipient> byUser = new LinkedHashMap<>();
        for (AlertRecipient recipient : recipients.findWithPhone()) {
            if (recipient.hasPhone()) {
                byUser.putIfAbsent(recipient.userId(), recipient);
            }
        }
        return List.copyOf(byUser.values());
    }

    static String requireReason(String reason) {
        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.length() < MIN_REASON_LENGTH || trimmed.length() > MAX_REASON_LENGTH) {
            throw new IllegalArgumentException("A reason of " + MIN_REASON_LENGTH + " to " + MAX_REASON_LENGTH
                    + " characters is required");
        }
        return trimmed;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.SECONDS);
    }
}
