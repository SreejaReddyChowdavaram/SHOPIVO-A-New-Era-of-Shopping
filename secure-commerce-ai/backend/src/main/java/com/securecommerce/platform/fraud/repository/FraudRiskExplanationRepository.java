package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudRiskExplanation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface FraudRiskExplanationRepository extends JpaRepository<FraudRiskExplanation, Long> {

    Optional<FraudRiskExplanation> findFirstByOrderIdOrderByEvaluatedAtDesc(Long orderId);

    List<FraudRiskExplanation> findByOrderIdOrderByEvaluatedAtDesc(Long orderId);

    Page<FraudRiskExplanation> findAllByOrderByEvaluatedAtDesc(Pageable pageable);

    @Query("SELECT e.featureSnapshot FROM FraudRiskExplanation e ORDER BY e.evaluatedAt DESC")
    List<String> findFeatureSnapshotsOrdered(Pageable pageable);

    @Query("SELECT MAX(e.evaluatedAt) FROM FraudRiskExplanation e")
    Instant findLatestEvaluatedAt();
}
