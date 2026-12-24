package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudTrustedLabel;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface FraudTrustedLabelRepository extends JpaRepository<FraudTrustedLabel, Long> {
    Optional<FraudTrustedLabel> findByLabelUuid(String labelUuid);
    Optional<FraudTrustedLabel> findByOrderId(Long orderId);
    boolean existsByOrderId(Long orderId);
    Page<FraudTrustedLabel> findAllByOrderByUpdatedAtDesc(Pageable pageable);
    Page<FraudTrustedLabel> findByAdjudicationOutcomeOrderByUpdatedAtDesc(String adjudicationOutcome, Pageable pageable);
    Page<FraudTrustedLabel> findByReviewStatusOrderByUpdatedAtDesc(String reviewStatus, Pageable pageable);

    @Query("SELECT l.adjudicationOutcome, COUNT(l) FROM FraudTrustedLabel l GROUP BY l.adjudicationOutcome")
    List<Object[]> countGroupByAdjudicationOutcome();

    @Query("SELECT COUNT(l) FROM FraudTrustedLabel l WHERE l.evidenceReference IS NULL OR TRIM(l.evidenceReference) = ''")
    long countMissingEvidence();
}
