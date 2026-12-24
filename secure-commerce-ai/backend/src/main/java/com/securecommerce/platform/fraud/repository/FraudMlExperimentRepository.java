package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudMlExperiment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface FraudMlExperimentRepository extends JpaRepository<FraudMlExperiment, Long> {
    Optional<FraudMlExperiment> findByExperimentId(String experimentId);
    Page<FraudMlExperiment> findAllByOrderByCreatedAtDesc(Pageable pageable);
    long countByStatus(String status);
    long countByStatusIn(Collection<String> statuses);
    List<FraudMlExperiment> findByDatasetVersionAndStatusOrderByCreatedAtDesc(String datasetVersion, String status);
    Optional<FraudMlExperiment> findFirstByOrderByCreatedAtDesc();
}
