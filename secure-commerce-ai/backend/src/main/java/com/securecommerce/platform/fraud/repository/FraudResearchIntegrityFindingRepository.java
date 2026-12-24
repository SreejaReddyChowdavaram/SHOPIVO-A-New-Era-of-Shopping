package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudResearchIntegrityFinding;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FraudResearchIntegrityFindingRepository extends JpaRepository<FraudResearchIntegrityFinding, Long> {
    Optional<FraudResearchIntegrityFinding> findByFindingId(String findingId);
    Page<FraudResearchIntegrityFinding> findAllByOrderByDetectedAtDesc(Pageable pageable);
    Page<FraudResearchIntegrityFinding> findByRunIdOrderByDetectedAtDesc(String runId, Pageable pageable);
    long countByResolutionStatus(String resolutionStatus);
    long countByResolutionStatusAndSeverity(String resolutionStatus, String severity);
}
