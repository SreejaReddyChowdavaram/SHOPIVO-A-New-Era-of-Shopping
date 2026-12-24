package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudRecoveryRecommendation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FraudRecoveryRecommendationRepository extends JpaRepository<FraudRecoveryRecommendation, Long> {
    Page<FraudRecoveryRecommendation> findAllByOrderByCreatedAtDesc(Pageable pageable);
    List<FraudRecoveryRecommendation> findByRecoveryStatusOrderByCreatedAtDesc(String recoveryStatus);
    long countByRecoveryStatus(String recoveryStatus);
    long countBySeverityAndRecoveryStatus(String severity, String recoveryStatus);
}
