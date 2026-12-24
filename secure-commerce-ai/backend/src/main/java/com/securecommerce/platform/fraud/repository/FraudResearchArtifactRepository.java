package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudResearchArtifact;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FraudResearchArtifactRepository extends JpaRepository<FraudResearchArtifact, Long> {
    Optional<FraudResearchArtifact> findByArtifactId(String artifactId);
    List<FraudResearchArtifact> findByRunIdOrderByCreatedAtDesc(String runId);
    Page<FraudResearchArtifact> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
