package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudExperimentBatch;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FraudExperimentBatchRepository extends JpaRepository<FraudExperimentBatch, Long> {
    Optional<FraudExperimentBatch> findByBatchId(String batchId);
    Optional<FraudExperimentBatch> findByIdempotencyKey(String idempotencyKey);
    Page<FraudExperimentBatch> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
