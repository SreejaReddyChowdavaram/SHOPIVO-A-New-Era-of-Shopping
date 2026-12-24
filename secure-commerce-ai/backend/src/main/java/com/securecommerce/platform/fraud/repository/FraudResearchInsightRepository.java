package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudResearchInsight;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface FraudResearchInsightRepository extends JpaRepository<FraudResearchInsight, Long> {
    Optional<FraudResearchInsight> findByInsightId(String insightId);
    Optional<FraudResearchInsight> findByDedupKey(String dedupKey);
    List<FraudResearchInsight> findByDedupKeyIn(Collection<String> dedupKeys);
    Page<FraudResearchInsight> findAllByOrderByLastDetectedAtDesc(Pageable pageable);
    long countByStatus(String status);
    long countByStatusAndSeverity(String status, String severity);
}
