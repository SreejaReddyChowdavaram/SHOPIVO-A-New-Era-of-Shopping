package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudCanaryMonitoringSnapshot;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface FraudCanaryMonitoringSnapshotRepository extends JpaRepository<FraudCanaryMonitoringSnapshot, Long> {
    Page<FraudCanaryMonitoringSnapshot> findAllByOrderBySnapshotAtDesc(Pageable pageable);
}
