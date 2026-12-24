package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudResearchPerfMetric;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface FraudResearchPerfMetricRepository extends JpaRepository<FraudResearchPerfMetric, Long> {
    Page<FraudResearchPerfMetric> findAllByOrderByRecordedAtDesc(Pageable pageable);

    @Query("SELECT m.operationName, COUNT(m), AVG(m.durationMs), MAX(m.durationMs) " +
           "FROM FraudResearchPerfMetric m GROUP BY m.operationName")
    List<Object[]> summarizeByOperation();
}
