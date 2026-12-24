package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudArtifactIntegrityCheck;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FraudArtifactIntegrityCheckRepository extends JpaRepository<FraudArtifactIntegrityCheck, Long> {
    List<FraudArtifactIntegrityCheck> findByArtifactIdOrderByValidatedAtDesc(String artifactId);
    Page<FraudArtifactIntegrityCheck> findAllByOrderByValidatedAtDesc(Pageable pageable);
    long countByValidationStatus(String validationStatus);
    long countByValidationStatusIn(java.util.List<String> statuses);
}
