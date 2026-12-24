package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudHybridScoreExperiment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

@Repository
public interface FraudHybridScoreExperimentRepository extends JpaRepository<FraudHybridScoreExperiment, Long> {
    Page<FraudHybridScoreExperiment> findAllByOrderByComputedAtDesc(Pageable pageable);

    @Query("SELECT COUNT(e) FROM FraudHybridScoreExperiment e WHERE e.hybridScore IS NOT NULL")
    long countComputed();

    @Query("SELECT AVG(e.ruleScore) FROM FraudHybridScoreExperiment e")
    Double avgRuleScore();

    @Query("SELECT AVG(e.hybridScore) FROM FraudHybridScoreExperiment e WHERE e.hybridScore IS NOT NULL")
    Double avgHybridScore();
}
