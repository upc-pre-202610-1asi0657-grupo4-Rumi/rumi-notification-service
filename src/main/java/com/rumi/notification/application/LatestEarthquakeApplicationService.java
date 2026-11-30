package com.rumi.notification.application;

import com.rumi.notification.domain.model.ReportedEarthquake;
import com.rumi.notification.domain.repository.LatestReportedEarthquakeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps the latest earthquake reported by the IGP from SeismicEventReported (T10b). Idempotent without processed
 * events: a repeated or older announcement does not replace what is stored (see {@link ReportedEarthquake#replaces}).
 */
@Service
public class LatestEarthquakeApplicationService {

    private final LatestReportedEarthquakeRepository repository;

    public LatestEarthquakeApplicationService(LatestReportedEarthquakeRepository repository) {
        this.repository = repository;
    }

    /**
     * @return whether the announcement replaced the stored earthquake
     */
    @Transactional
    public boolean apply(ReportedEarthquake reported) {
        if (!reported.replaces(repository.findForUpdate().orElse(null))) {
            return false;
        }
        repository.save(reported);
        return true;
    }
}
