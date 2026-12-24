package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudResearchEvidenceBundle;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FraudResearchEvidenceBundleRepository extends JpaRepository<FraudResearchEvidenceBundle, Long> {
    Optional<FraudResearchEvidenceBundle> findByBundleId(String bundleId);
    Page<FraudResearchEvidenceBundle> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
