package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudDeploymentReadinessAssessment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FraudDeploymentReadinessAssessmentRepository extends JpaRepository<FraudDeploymentReadinessAssessment, Long> {
    Optional<FraudDeploymentReadinessAssessment> findByAssessmentId(String assessmentId);
    Optional<FraudDeploymentReadinessAssessment> findFirstByOrderByCreatedAtDesc();
    Page<FraudDeploymentReadinessAssessment> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
