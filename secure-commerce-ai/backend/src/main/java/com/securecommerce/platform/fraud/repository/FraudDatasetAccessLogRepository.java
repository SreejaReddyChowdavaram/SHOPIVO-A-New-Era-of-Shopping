package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudDatasetAccessLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FraudDatasetAccessLogRepository extends JpaRepository<FraudDatasetAccessLog, Long> {
    Page<FraudDatasetAccessLog> findAllByOrderByAccessedAtDesc(Pageable pageable);
    Page<FraudDatasetAccessLog> findByDatasetVersionOrderByAccessedAtDesc(String datasetVersion, Pageable pageable);
}
