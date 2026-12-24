package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudRetryAttemptLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FraudRetryAttemptLogRepository extends JpaRepository<FraudRetryAttemptLog, Long> {
    Page<FraudRetryAttemptLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
    long countByOutcome(String outcome);
    long countByOperationTypeAndOutcome(String operationType, String outcome);
}
