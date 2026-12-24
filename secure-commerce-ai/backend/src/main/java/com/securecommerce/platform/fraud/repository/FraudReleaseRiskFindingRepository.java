package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudReleaseRiskFinding;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FraudReleaseRiskFindingRepository extends JpaRepository<FraudReleaseRiskFinding, Long> {
    List<FraudReleaseRiskFinding> findByAssessmentIdOrderByCreatedAtAsc(String assessmentId);
    Page<FraudReleaseRiskFinding> findByAssessmentIdOrderByCreatedAtAsc(String assessmentId, Pageable pageable);
    Page<FraudReleaseRiskFinding> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
