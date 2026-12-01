package com.rumi.notification.application;

import com.rumi.notification.domain.event.PlatformSmsSent;
import com.rumi.notification.domain.model.AlertRecipient;
import com.rumi.notification.domain.model.PlatformSmsCampaign;
import com.rumi.notification.domain.model.PlatformSmsStateException;
import com.rumi.notification.domain.model.PlatformSmsTemplate;
import com.rumi.notification.domain.model.ReportedEarthquake;
import com.rumi.notification.domain.repository.LatestReportedEarthquakeRepository;
import com.rumi.notification.domain.repository.PlatformSmsCampaignRepository;
import com.rumi.notification.domain.service.PlatformSmsDispatcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlatformSmsServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-30T15:00:00Z");
    private static final UUID ADMIN = UUID.fromString("a1a1a1a1-0000-4000-8000-000000000001");
    private static final UUID OTHER_ADMIN = UUID.fromString("a1a1a1a1-0000-4000-8000-000000000002");
    private static final UUID BUILDING = UUID.fromString("7a9b3c1d-2e4f-4b6a-8c0d-1e2f3a4b5c6d");
    private static final UUID OTHER_BUILDING = UUID.fromString("1f2e3d4c-5b6a-4978-8695-a4b3c2d1e0f9");
    private static final UUID ANA = UUID.fromString("d4e5f6a7-b8c9-4d0e-9f1a-2b3c4d5e6f70");
    private static final UUID LUIS = UUID.fromString("e5f6a7b8-c9d0-4e1f-8a2b-3c4d5e6f7a81");
    private static final UUID SIN_TELEFONO = UUID.fromString("f6a7b8c9-d0e1-4f2a-9b3c-4d5e6f7a8b92");
    private static final String REASON = "Simulacro nacional del 5 de diciembre";

    private final MutableTime clock = new MutableTime(NOW);
    private final InMemoryAlertRecipientRepository recipients = new InMemoryAlertRecipientRepository();
    private final InMemoryCampaigns campaigns = new InMemoryCampaigns();
    private final FixedEarthquake earthquakes = new FixedEarthquake();
    private final CapturingDispatcher dispatcher = new CapturingDispatcher();
    private final RecordingNotificationEventOutbox outbox = new RecordingNotificationEventOutbox();
    private PlatformSmsService service = service(200, 300);

    private PlatformSmsService service(int maxPerSend, int maxPerHour) {
        return new PlatformSmsService(campaigns, recipients, earthquakes, dispatcher, outbox,
                new PlatformSmsPolicy(Duration.ofMinutes(10), maxPerSend, maxPerHour, new BigDecimal("0.05")), clock);
    }

    @BeforeEach
    void members() {
        recipients.recipients.add(new AlertRecipient(ANA, BUILDING, "ana@rumi.pe", "+51987654321"));
        recipients.recipients.add(new AlertRecipient(ANA, OTHER_BUILDING, "ana@rumi.pe", "+51987654321"));
        recipients.recipients.add(new AlertRecipient(LUIS, BUILDING, "luis@rumi.pe", "+51912345678"));
        recipients.recipients.add(new AlertRecipient(SIN_TELEFONO, BUILDING, "sin@rumi.pe"));
    }

    @Test
    void aPreviewHasTheCanonicalTextTheRecipientsWithConsentAndTheCost() {
        PlatformSmsPreview preview = service.preview(ADMIN, PlatformSmsTemplate.CHANNEL_TEST, null);

        assertThat(preview.text()).isEqualTo(PlatformSmsTexts.CHANNEL_TEST);
        assertThat(preview.length()).isEqualTo(PlatformSmsTexts.CHANNEL_TEST.length());
        assertThat(preview.recipients()).isEqualTo(2);
        assertThat(preview.estimatedCostUsd()).isEqualByComparingTo("0.10");
        assertThat(preview.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(10)));
        assertThat(campaigns.byId.get(preview.previewId()).getStatus()).isEqualTo(PlatformSmsCampaign.Status.PREVIEWED);
        assertThat(dispatcher.recipients).isEmpty();
        assertThat(outbox.events).isEmpty();
    }

    @Test
    void theConfirmedSendGoesOncePerMemberWithConsentAndIsAudited() {
        PlatformSmsPreview preview = service.preview(ADMIN, PlatformSmsTemplate.CHANNEL_TEST, null);
        clock.advance(Duration.ofMinutes(2));

        PlatformSmsReceipt receipt = service.send(ADMIN, preview.previewId(), "  " + REASON + "  ", true);

        assertThat(receipt.campaignId()).isEqualTo(preview.previewId());
        assertThat(receipt.recipients()).isEqualTo(2);
        assertThat(dispatcher.recipients).extracting(AlertRecipient::userId).containsExactlyInAnyOrder(ANA, LUIS);
        assertThat(dispatcher.text).isEqualTo(PlatformSmsTexts.CHANNEL_TEST);
        PlatformSmsCampaign sent = campaigns.byId.get(preview.previewId());
        assertThat(sent.getStatus()).isEqualTo(PlatformSmsCampaign.Status.SENT);
        assertThat(sent.getReason()).isEqualTo(REASON);
        assertThat(sent.getSentRecipients()).isEqualTo(2);
        assertThat(outbox.events).singleElement().isInstanceOfSatisfying(PlatformSmsSent.class, event -> {
            assertThat(event.campaignId()).isEqualTo(preview.previewId());
            assertThat(event.actorId()).isEqualTo(ADMIN);
            assertThat(event.actorRole()).isEqualTo("PLATFORM_ADMIN");
            assertThat(event.template()).isEqualTo("CHANNEL_TEST");
            assertThat(event.recipients()).isEqualTo(2);
            assertThat(event.reason()).isEqualTo(REASON);
            assertThat(event.occurredAt()).isEqualTo(NOW.plus(Duration.ofMinutes(2)));
            assertThat(event.toString()).doesNotContain("+51", "Rumi:");
        });
    }

    @Test
    void aPreviewIsSentOnlyOnceOnlyByItsAdminAndBeforeItExpires() {
        UUID previewId = service.preview(ADMIN, PlatformSmsTemplate.CHANNEL_TEST, null).previewId();

        assertThatThrownBy(() -> service.send(OTHER_ADMIN, previewId, REASON, true))
                .isInstanceOf(PlatformSmsStateException.class)
                .hasMessage("Only the platform administrator who asked for the preview can send it");
        service.send(ADMIN, previewId, REASON, true);
        assertThatThrownBy(() -> service.send(ADMIN, previewId, REASON, true))
                .isInstanceOf(PlatformSmsStateException.class)
                .hasMessageContaining("was already sent");

        UUID expired = service.preview(ADMIN, PlatformSmsTemplate.CHANNEL_TEST, null).previewId();
        clock.advance(Duration.ofMinutes(10));
        assertThatThrownBy(() -> service.send(ADMIN, expired, REASON, true))
                .isInstanceOf(PlatformSmsStateException.class)
                .hasMessageContaining("expired");
        assertThat(outbox.events).hasSize(1);
    }

    @Test
    void theSendNeedsConfirmationAReasonAndAKnownPreview() {
        UUID previewId = service.preview(ADMIN, PlatformSmsTemplate.CHANNEL_TEST, null).previewId();

        assertThatThrownBy(() -> service.send(ADMIN, previewId, REASON, false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Sending an SMS to the members needs confirm=true");
        assertThatThrownBy(() -> service.send(ADMIN, previewId, "corto", true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A reason of 10 to 500 characters is required");
        assertThatThrownBy(() -> service.send(ADMIN, UUID.randomUUID(), REASON, true))
                .isInstanceOf(PlatformSmsStateException.class)
                .hasMessageContaining("No preview has the id");
        assertThat(dispatcher.recipients).isEmpty();
    }

    @Test
    void theCapsPerSendAndPerHourStopTheSendBeforeAnySms() {
        service = service(1, 300);
        UUID tooMany = service.preview(ADMIN, PlatformSmsTemplate.CHANNEL_TEST, null).previewId();
        assertThatThrownBy(() -> service.send(ADMIN, tooMany, REASON, true))
                .isInstanceOf(PlatformSmsStateException.class)
                .hasMessage("The SMS would reach 2 members; a send reaches at most 1");

        service = service(200, 3);
        service.send(ADMIN, service.preview(ADMIN, PlatformSmsTemplate.CHANNEL_TEST, null).previewId(), REASON, true);
        UUID overTheHour = service.preview(ADMIN, PlatformSmsTemplate.CHANNEL_TEST, null).previewId();
        assertThatThrownBy(() -> service.send(ADMIN, overTheHour, REASON, true))
                .isInstanceOf(PlatformSmsRateLimitException.class)
                .hasMessage("2 platform SMS were sent in the last hour; 2 more would exceed the cap of 3");

        clock.advance(Duration.ofMinutes(61));
        UUID nextHour = service.preview(ADMIN, PlatformSmsTemplate.CHANNEL_TEST, null).previewId();
        assertThat(service.send(ADMIN, nextHour, REASON, true).recipients()).isEqualTo(2);
    }

    @Test
    void nobodyWithConsentMeansNothingToSend() {
        recipients.recipients.clear();
        UUID previewId = service.preview(ADMIN, PlatformSmsTemplate.CHANNEL_TEST, null).previewId();

        assertThatThrownBy(() -> service.send(ADMIN, previewId, REASON, true))
                .isInstanceOf(PlatformSmsStateException.class)
                .hasMessage("No member of a building has an alert phone with consent");
    }

    @Test
    void theEarthquakeTemplateNeedsAnEarthquakeReportedByTheIgp() {
        assertThatThrownBy(() -> service.preview(ADMIN, PlatformSmsTemplate.LATEST_EARTHQUAKE, null))
                .isInstanceOf(PlatformSmsStateException.class)
                .hasMessage("The IGP has not reported an earthquake yet");

        earthquakes.latest = new ReportedEarthquake("2026-0715", 4.8, "25 km al SO de Lima", -12.2, -77.1, 30.0,
                Instant.parse("2026-11-30T14:05:00Z"), Instant.parse("2026-11-30T14:10:00Z"));
        assertThat(service.preview(ADMIN, PlatformSmsTemplate.LATEST_EARTHQUAKE, null).text())
                .isEqualTo("Rumi: el IGP reporto un sismo M4.8 el 30/11 a las 09:05, 25 km al SO de Lima. "
                        + "Informativo, no es alerta oficial.");
    }

    @Test
    void theDrillTemplateNeedsItsDate() {
        assertThat(service.preview(ADMIN, PlatformSmsTemplate.DRILL_SCHEDULED,
                Map.of("scheduledAt", "2026-12-05T10:00:00-05:00")).text())
                .isEqualTo("Rumi: simulacro de sismo programado el 05/12/2026 a las 10:00 (hora de Lima). "
                        + "Revisa el plan de evacuacion de tu edificio.");
        assertThatThrownBy(() -> service.preview(ADMIN, PlatformSmsTemplate.DRILL_SCHEDULED, Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("DRILL_SCHEDULED needs params.scheduledAt (ISO 8601)");
    }

    /** A clock the test moves forward. */
    private static final class MutableTime extends Clock {

        private Instant now;

        MutableTime(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private static final class InMemoryCampaigns implements PlatformSmsCampaignRepository {

        final Map<UUID, PlatformSmsCampaign> byId = new HashMap<>();

        @Override
        public void save(PlatformSmsCampaign campaign) {
            byId.put(campaign.getId(), campaign);
        }

        @Override
        public Optional<PlatformSmsCampaign> findForUpdate(UUID id) {
            return Optional.ofNullable(byId.get(id));
        }

        @Override
        public int countSentSince(Instant since) {
            return byId.values().stream()
                    .filter(campaign -> campaign.getStatus() == PlatformSmsCampaign.Status.SENT
                            && !campaign.getSentAt().isBefore(since))
                    .mapToInt(PlatformSmsCampaign::getSentRecipients)
                    .sum();
        }
    }

    private static final class FixedEarthquake implements LatestReportedEarthquakeRepository {

        ReportedEarthquake latest;

        @Override
        public Optional<ReportedEarthquake> findForUpdate() {
            return Optional.ofNullable(latest);
        }

        @Override
        public void save(ReportedEarthquake earthquake) {
            latest = earthquake;
        }
    }

    private static final class CapturingDispatcher implements PlatformSmsDispatcher {

        List<AlertRecipient> recipients = new ArrayList<>();
        String text;

        @Override
        public void dispatch(UUID campaignId, String text, List<AlertRecipient> recipients) {
            this.text = text;
            this.recipients = new ArrayList<>(recipients);
        }
    }
}
