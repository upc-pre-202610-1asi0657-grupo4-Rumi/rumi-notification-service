package com.rumi.notification.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class ReportedEarthquakeTest {

    private static final Instant OCCURRED = Instant.parse("2026-11-28T02:55:34Z");
    private static final Instant REPORTED = Instant.parse("2026-11-28T02:57:00Z");
    private static final ReportedEarthquake STORED = quake("2026-836", 4.4, OCCURRED, REPORTED);

    @Test
    void anythingReplacesNothing() {
        assertThat(STORED.replaces(null)).isTrue();
    }

    @Test
    void aLaterEarthquakeReplacesAnEarlierOneButNotTheOtherWayAround() {
        ReportedEarthquake later = quake("2026-837", 3.4, OCCURRED.plusSeconds(600), REPORTED.plusSeconds(600));

        assertThat(later.replaces(STORED)).isTrue();
        assertThat(STORED.replaces(later)).isFalse();
    }

    @Test
    void aNewerRevisionOfTheSameReportReplacesIt() {
        ReportedEarthquake revised = quake("2026-836", 4.6, OCCURRED, REPORTED.plusSeconds(60));

        assertThat(revised.replaces(STORED)).isTrue();
        assertThat(STORED.replaces(revised)).isFalse();
    }

    @Test
    void theSameReportAnnouncedAgainChangesNothing() {
        ReportedEarthquake announcedAgainAtStartup = quake("2026-836", 4.4, OCCURRED, REPORTED.plusSeconds(3600));

        assertThat(announcedAgainAtStartup.replaces(STORED)).isFalse();
    }

    private static ReportedEarthquake quake(String code, double magnitude, Instant occurredAt, Instant reportedAt) {
        return new ReportedEarthquake(code, magnitude, "108 km al S de Tacna, Tacna - Tacna", -18.98, -70.31, 32.0,
                occurredAt, reportedAt);
    }
}
