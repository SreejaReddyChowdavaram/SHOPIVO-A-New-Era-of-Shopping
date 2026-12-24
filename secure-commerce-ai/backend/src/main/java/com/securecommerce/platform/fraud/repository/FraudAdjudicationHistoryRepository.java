package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudAdjudicationHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface FraudAdjudicationHistoryRepository extends JpaRepository<FraudAdjudicationHistory, Long> {
    Page<FraudAdjudicationHistory> findByOrderIdOrderByAdjudicatedAtDesc(Long orderId, Pageable pageable);
    Page<FraudAdjudicationHistory> findAllByOrderByAdjudicatedAtDesc(Pageable pageable);
    long countByLabelMaturity(String labelMaturity);

    @org.springframework.data.jpa.repository.Query("SELECT COUNT(DISTINCT h.order.id) FROM FraudAdjudicationHistory h")
    long countDistinctOrderIds();

    @org.springframework.data.jpa.repository.Query("SELECT h FROM FraudAdjudicationHistory h WHERE h.adjudicatedAt >= :since ORDER BY h.adjudicatedAt DESC")
    java.util.List<FraudAdjudicationHistory> findAdjudicatedSince(@org.springframework.data.repository.query.Param("since") java.time.Instant since, Pageable pageable);
}
