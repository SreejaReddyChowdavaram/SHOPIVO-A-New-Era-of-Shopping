package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudExperimentRun;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FraudExperimentRunRepository extends JpaRepository<FraudExperimentRun, Long> {
    Optional<FraudExperimentRun> findByRunId(String runId);
    List<FraudExperimentRun> findByBatchIdOrderByCreatedAtAsc(String batchId);
    Page<FraudExperimentRun> findAllByOrderByCreatedAtDesc(Pageable pageable);
    long countByStatusIn(List<String> statuses);
}
