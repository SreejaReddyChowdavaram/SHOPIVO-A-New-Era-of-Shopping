package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudMlMonitoringRun;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface FraudMlMonitoringRunRepository extends JpaRepository<FraudMlMonitoringRun, Long> {
    Optional<FraudMlMonitoringRun> findByRunId(String runId);
    Optional<FraudMlMonitoringRun> findFirstByOrderByCreatedAtDesc();
    Page<FraudMlMonitoringRun> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
