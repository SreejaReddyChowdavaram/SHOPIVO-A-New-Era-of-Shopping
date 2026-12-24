package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudMlMonitoringAlert;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface FraudMlMonitoringAlertRepository extends JpaRepository<FraudMlMonitoringAlert, Long> {
    Optional<FraudMlMonitoringAlert> findByAlertId(String alertId);
    Page<FraudMlMonitoringAlert> findAllByOrderByCreatedAtDesc(Pageable pageable);
    Page<FraudMlMonitoringAlert> findByStatusOrderByCreatedAtDesc(String status, Pageable pageable);
    long countByStatus(String status);
    long countByStatusAndSeverity(String status, String severity);
    boolean existsByDedupKeyAndCreatedAtAfter(String dedupKey, Instant after);
}
