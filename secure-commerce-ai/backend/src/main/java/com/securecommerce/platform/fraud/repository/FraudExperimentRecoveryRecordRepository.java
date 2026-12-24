package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudExperimentRecoveryRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FraudExperimentRecoveryRecordRepository extends JpaRepository<FraudExperimentRecoveryRecord, Long> {
    Optional<FraudExperimentRecoveryRecord> findByRecoveryId(String recoveryId);
    List<FraudExperimentRecoveryRecord> findByRunIdOrderByCreatedAtDesc(String runId);
    Page<FraudExperimentRecoveryRecord> findAllByOrderByCreatedAtDesc(Pageable pageable);
    long countByRecoveryStatus(String recoveryStatus);
    boolean existsByRunIdAndRecoveryStatus(String runId, String recoveryStatus);
}
