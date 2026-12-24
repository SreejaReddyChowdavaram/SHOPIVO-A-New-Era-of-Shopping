package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudResearchInsightHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FraudResearchInsightHistoryRepository extends JpaRepository<FraudResearchInsightHistory, Long> {
    Page<FraudResearchInsightHistory> findAllByOrderByChangedAtDesc(Pageable pageable);
    Page<FraudResearchInsightHistory> findByInsightIdOrderByChangedAtDesc(String insightId, Pageable pageable);
}
