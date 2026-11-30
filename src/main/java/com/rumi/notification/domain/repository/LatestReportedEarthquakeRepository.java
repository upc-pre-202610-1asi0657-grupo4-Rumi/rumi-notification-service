package com.rumi.notification.domain.repository;

import com.rumi.notification.domain.model.ReportedEarthquake;

import java.util.Optional;

/**
 * The one latest earthquake reported by the IGP (T10b).
 */
public interface LatestReportedEarthquakeRepository {

    /** The stored earthquake, locked until the end of the transaction so two deliveries never overwrite each other. */
    Optional<ReportedEarthquake> findForUpdate();

    void save(ReportedEarthquake earthquake);
}
