package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudResearchGovernanceAssessment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FraudResearchGovernanceAssessmentRepository extends JpaRepository<FraudResearchGovernanceAssessment, Long> {
    Optional<FraudResearchGovernanceAssessment> findByAssessmentId(String assessmentId);
    Page<FraudResearchGovernanceAssessment> findAllByOrderByCreatedAtDesc(Pageable pageable);
    Page<FraudResearchGovernanceAssessment> findByDatasetVersionOrderByCreatedAtDesc(String datasetVersion, Pageable pageable);
}
