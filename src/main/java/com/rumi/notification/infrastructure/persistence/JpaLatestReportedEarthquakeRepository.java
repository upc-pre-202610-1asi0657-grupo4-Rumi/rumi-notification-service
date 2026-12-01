package com.rumi.notification.infrastructure.persistence;

import com.rumi.notification.domain.model.ReportedEarthquake;
import com.rumi.notification.domain.repository.LatestReportedEarthquakeRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public class JpaLatestReportedEarthquakeRepository implements LatestReportedEarthquakeRepository {

    private final SpringDataLatestReportedEarthquakeRepository springDataRepository;

    public JpaLatestReportedEarthquakeRepository(SpringDataLatestReportedEarthquakeRepository springDataRepository) {
        this.springDataRepository = springDataRepository;
    }

    @Override
    public Optional<ReportedEarthquake> findForUpdate() {
        return springDataRepository.findSingleRowForUpdate().map(LatestReportedEarthquakeJpaEntity::toDomain);
    }

    @Override
    public void save(ReportedEarthquake earthquake) {
        springDataRepository.save(new LatestReportedEarthquakeJpaEntity(earthquake));
    }
}
