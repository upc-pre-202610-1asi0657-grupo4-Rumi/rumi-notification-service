package com.rumi.notification.infrastructure.persistence;

import com.rumi.notification.domain.model.ReportedEarthquake;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * The single row of latest_reported_earthquake (id = 1).
 */
@Entity
@Table(name = "latest_reported_earthquake")
public class LatestReportedEarthquakeJpaEntity {

    static final short SINGLE_ROW = 1;

    @Id
    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "id")
    private Short id;

    @Column(name = "igp_code", nullable = false, length = 20)
    private String igpCode;

    @Column(name = "magnitude", nullable = false)
    private double magnitude;

    @Column(name = "reference", nullable = false, length = 300)
    private String reference;

    @Column(name = "latitude", nullable = false)
    private double latitude;

    @Column(name = "longitude", nullable = false)
    private double longitude;

    @Column(name = "depth_km")
    private Double depthKm;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "reported_at", nullable = false)
    private Instant reportedAt;

    protected LatestReportedEarthquakeJpaEntity() {
    }

    LatestReportedEarthquakeJpaEntity(ReportedEarthquake earthquake) {
        this.id = SINGLE_ROW;
        this.igpCode = earthquake.igpCode();
        this.magnitude = earthquake.magnitude();
        this.reference = earthquake.reference();
        this.latitude = earthquake.latitude();
        this.longitude = earthquake.longitude();
        this.depthKm = earthquake.depthKm();
        this.occurredAt = earthquake.occurredAt();
        this.reportedAt = earthquake.reportedAt();
    }

    ReportedEarthquake toDomain() {
        return new ReportedEarthquake(igpCode, magnitude, reference, latitude, longitude, depthKm, occurredAt,
                reportedAt);
    }
}
