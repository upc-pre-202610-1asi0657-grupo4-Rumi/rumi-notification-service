package com.rumi.notification.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * The latest earthquake reported by the IGP, as announced by Seismic (SeismicEventReported, T10b). The platform SMS
 * template LATEST_EARTHQUAKE (T10e) is composed from it without calling Seismic or the IGP.
 *
 * @param depthKm    null when the IGP did not report it
 * @param reportedAt when Seismic stored or revised the report: a revision of the same code replaces it
 */
public record ReportedEarthquake(String igpCode, double magnitude, String reference, double latitude,
                                 double longitude, Double depthKm, Instant occurredAt, Instant reportedAt) {

    public ReportedEarthquake {
        Objects.requireNonNull(igpCode, "igpCode is required");
        Objects.requireNonNull(reference, "reference is required");
        Objects.requireNonNull(occurredAt, "occurredAt is required");
        Objects.requireNonNull(reportedAt, "reportedAt is required");
    }

    /**
     * Whether this report should replace {@code current}: a later earthquake, or a newer revision of the same one.
     * An announcement repeated (Seismic announces the latest again at startup) changes nothing.
     */
    public boolean replaces(ReportedEarthquake current) {
        if (current == null) {
            return true;
        }
        if (igpCode.equals(current.igpCode)) {
            return reportedAt.isAfter(current.reportedAt) && !equalsIgnoringReportTime(current);
        }
        return occurredAt.isAfter(current.occurredAt);
    }

    private boolean equalsIgnoringReportTime(ReportedEarthquake other) {
        return Double.compare(magnitude, other.magnitude) == 0 && reference.equals(other.reference)
                && Double.compare(latitude, other.latitude) == 0 && Double.compare(longitude, other.longitude) == 0
                && Objects.equals(depthKm, other.depthKm) && occurredAt.equals(other.occurredAt);
    }
}
